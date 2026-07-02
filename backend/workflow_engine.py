"""
workflow_engine.py
==================
Движок состояний для гарантийных заявок и автогенерации досудебных претензий.

Архитектура:
  1. При появлении новой ямы (pothole) — проверяем PostGIS на пересечение
     с участками дорог, у которых contracts.warranty_until > NOW().
  2. Если пересечение есть — создаём WarrantyTicket в статусе OPEN.
  3. Уведомляем подрядчика (email + Telegram + опционально eOtinish).
  4. APScheduler раз в час проверяет: если deadline < NOW() AND status != RESOLVED —
     переводим в OVERDUE и генерим PDF досудебной претензии.
"""
from __future__ import annotations

import logging
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Optional

from sqlalchemy import text
from sqlalchemy.orm import Session

logger = logging.getLogger(__name__)

# Срок устранения по умолчанию (рабочих дней), если в договоре явно не указан
DEFAULT_RESOLUTION_DAYS = 10

# Радиус, в котором считаем, что яма "лежит" на участке (метров)
SEGMENT_MATCH_RADIUS_M = 12


# ----------------------------------------------------------------------
# 1. Связывание ямы с гарантийным договором
# ----------------------------------------------------------------------

def link_pothole_to_warranty(session: Session, pothole_id: int) -> Optional[int]:
    """
    Ищет действующий гарантийный участок под ямой и создаёт WarrantyTicket.

    Возвращает id созданного тикета, либо None если яма не на гарантии.
    """
    row = session.execute(text("""
        SELECT
            p.id          AS pothole_id,
            rs.id         AS segment_id,
            c.id          AS contract_id,
            c.warranty_until,
            c.supplier_bin,
            c.supplier_name
        FROM potholes p
        JOIN road_segments rs
          ON ST_DWithin(p.location, rs.geom, :radius)
        JOIN contracts c
          ON c.id = rs.contract_id
         AND c.warranty_until > NOW()::date
        WHERE p.id = :pothole_id
        ORDER BY ST_Distance(p.location, rs.geom)
        LIMIT 1
    """), {"pothole_id": pothole_id, "radius": SEGMENT_MATCH_RADIUS_M}).mappings().first()

    if not row:
        logger.info("pothole %s не на гарантийном участке", pothole_id)
        return None

    # Проверяем, нет ли уже открытого тикета на эту яму
    existing = session.execute(text("""
        SELECT id FROM warranty_tickets
        WHERE pothole_id = :pid AND status IN ('OPEN', 'IN_PROGRESS', 'OVERDUE')
    """), {"pid": pothole_id}).scalar()
    if existing:
        logger.info("на яму %s уже есть активный тикет %s", pothole_id, existing)
        return existing

    deadline = _compute_deadline(session, row["contract_id"])

    new_ticket_id = session.execute(text("""
        INSERT INTO warranty_tickets
            (pothole_id, segment_id, contract_id, deadline, status, created_at)
        VALUES (:pothole_id, :segment_id, :contract_id, :deadline, 'OPEN', NOW())
        RETURNING id
    """), {
        "pothole_id": row["pothole_id"],
        "segment_id": row["segment_id"],
        "contract_id": row["contract_id"],
        "deadline": deadline,
    }).scalar()

    session.commit()
    logger.info("создан тикет %s (deadline=%s)", new_ticket_id, deadline)

    # Уведомления — асинхронно
    _notify_supplier_async(new_ticket_id)
    return new_ticket_id


def _compute_deadline(session: Session, contract_id: int) -> datetime:
    """
    Срок устранения = NOW() + (срок из договора или DEFAULT_RESOLUTION_DAYS) рабочих дней.

    Учитывает выходные. В production — учитывать ещё и официальные праздники РК.
    """
    days = session.execute(text("""
        SELECT COALESCE(resolution_days, :default_days) FROM contracts WHERE id = :cid
    """), {"default_days": DEFAULT_RESOLUTION_DAYS, "cid": contract_id}).scalar() or DEFAULT_RESOLUTION_DAYS

    deadline = datetime.now(timezone.utc)
    added = 0
    while added < days:
        deadline += timedelta(days=1)
        if deadline.weekday() < 5:  # пн-пт
            added += 1
    return deadline


# ----------------------------------------------------------------------
# 2. Watcher просроченных тикетов — авто-претензия
# ----------------------------------------------------------------------

def process_overdue_tickets(session: Session) -> int:
    """
    Запускается по cron'у каждый час.
    Переводит просроченные тикеты в OVERDUE и создаёт досудебную претензию.
    """
    overdue_ids = [r[0] for r in session.execute(text("""
        UPDATE warranty_tickets
        SET status = 'OVERDUE'
        WHERE status IN ('OPEN', 'IN_PROGRESS')
          AND deadline < NOW()
        RETURNING id
    """)).fetchall()]

    for ticket_id in overdue_ids:
        try:
            generate_pretrial_claim(session, ticket_id)
        except Exception:
            logger.exception("не удалось сгенерировать претензию по тикету %s", ticket_id)

    session.commit()
    return len(overdue_ids)


# ----------------------------------------------------------------------
# 3. Генерация досудебной претензии (PDF)
# ----------------------------------------------------------------------

PRETRIAL_TEMPLATE_HTML = """
<!DOCTYPE html>
<html><head><meta charset="utf-8"><style>
  body { font-family: 'Times New Roman', serif; font-size: 12pt; margin: 2cm; }
  h1 { text-align: center; font-size: 14pt; }
  .header { margin-bottom: 2em; }
  .meta { float: right; }
  table { border-collapse: collapse; width: 100%; margin: 1em 0; }
  th, td { border: 1px solid #444; padding: 6px; }
</style></head><body>

<div class="header">
  <div class="meta">
    <b>Кому:</b> {supplier_name}<br>
    БИН: {supplier_bin}
  </div>
  <div>
    <b>От:</b> {customer_name}<br>
    БИН: {customer_bin}<br>
    Исх. № {claim_number} от {today}
  </div>
</div>
<div style="clear: both;"></div>

<h1>ДОСУДЕБНАЯ ПРЕТЕНЗИЯ<br>о ненадлежащем исполнении гарантийных обязательств</h1>

<p>Между {customer_name} (далее — Заказчик) и {supplier_name} (далее — Подрядчик)
{sign_date} был заключён договор № {contract_number} на выполнение работ по укладке
асфальтобетонного покрытия на участке {segment_description}.</p>

<p>Согласно пункту 8.1 указанного договора, Подрядчик предоставил гарантию
качества выполненных работ сроком на {warranty_months} месяцев, действующую до {warranty_until}.</p>

<p>{deadline_date} в адрес Подрядчика была направлена заявка № {ticket_number} об устранении
дефекта дорожного покрытия (ямы), выявленного на гарантийном участке.
Срок устранения, предусмотренный договором — до {deadline_date}.</p>

<p><b>На дату составления настоящей претензии дефект Подрядчиком не устранён.</b></p>

<p>На основании статей 350 и 360 Гражданского кодекса Республики Казахстан, требуем:</p>
<ol>
  <li>В течение 10 (десяти) календарных дней с момента получения настоящей претензии
      устранить выявленный дефект.</li>
  <li>Уплатить пеню в размере 0,1% от стоимости договора за каждый день просрочки,
      что на дату составления претензии составляет {penalty_amount} тенге.</li>
</ol>

<p>В случае неудовлетворения требований в указанный срок Заказчик оставляет за собой
право обратиться в суд для защиты нарушенных прав.</p>

<p>Приложения:</p>
<ol>
  <li>Копия акта осмотра дефекта от {ticket_created}.</li>
  <li>Фотофиксация ({photo_count} файла).</li>
  <li>Выписка из электронной системы Road Monitor RK по тикету № {ticket_number}.</li>
</ol>

<br><br>
<p>{lawyer_position}<br>
________________ {lawyer_name}<br>
М.П.</p>

</body></html>
"""


def generate_pretrial_claim(session: Session, ticket_id: int) -> int:
    """
    Собирает данные по тикету, рендерит HTML, конвертирует в PDF, сохраняет в S3,
    создаёт запись в pretrial_claims.
    """
    data = session.execute(text("""
        SELECT
            wt.id                AS ticket_id,
            wt.created_at        AS ticket_created,
            wt.deadline          AS deadline,
            c.id                 AS contract_id,
            c.contract_number    AS contract_number,
            c.sign_date          AS sign_date,
            c.total_sum          AS total_sum,
            c.warranty_months    AS warranty_months,
            c.warranty_until     AS warranty_until,
            c.customer_bin       AS customer_bin,
            c.customer_name      AS customer_name,
            c.supplier_bin       AS supplier_bin,
            c.supplier_name      AS supplier_name,
            rs.street_name       AS street_name,
            rs.from_landmark     AS from_landmark,
            rs.to_landmark       AS to_landmark,
            p.photo_urls         AS photo_urls
        FROM warranty_tickets wt
        JOIN contracts c       ON c.id  = wt.contract_id
        JOIN road_segments rs  ON rs.id = wt.segment_id
        JOIN potholes p        ON p.id  = wt.pothole_id
        WHERE wt.id = :tid
    """), {"tid": ticket_id}).mappings().one()

    claim_number = f"RM-{datetime.now().strftime('%Y%m')}-{ticket_id:06d}"
    days_overdue = max(1, (datetime.now(timezone.utc) - data["deadline"]).days)
    penalty = float(data["total_sum"]) * 0.001 * days_overdue

    html = PRETRIAL_TEMPLATE_HTML.format(
        supplier_name=data["supplier_name"],
        supplier_bin=data["supplier_bin"],
        customer_name=data["customer_name"],
        customer_bin=data["customer_bin"],
        claim_number=claim_number,
        today=datetime.now().strftime("%d.%m.%Y"),
        sign_date=data["sign_date"].strftime("%d.%m.%Y") if data["sign_date"] else "—",
        contract_number=data["contract_number"],
        segment_description=f"{data['street_name']} ({data['from_landmark']} — {data['to_landmark']})",
        warranty_months=data["warranty_months"],
        warranty_until=data["warranty_until"].strftime("%d.%m.%Y"),
        ticket_number=ticket_id,
        ticket_created=data["ticket_created"].strftime("%d.%m.%Y"),
        deadline_date=data["deadline"].strftime("%d.%m.%Y"),
        penalty_amount=f"{penalty:,.0f}".replace(",", " "),
        photo_count=len(data["photo_urls"] or []),
        lawyer_position="Главный юрисконсульт",
        lawyer_name="________________________",
    )

    pdf_path = _render_pdf(html, claim_number)
    pdf_url = _upload_to_s3(pdf_path, f"claims/{claim_number}.pdf")

    new_claim_id = session.execute(text("""
        INSERT INTO pretrial_claims
            (ticket_id, claim_number, generated_pdf_url, status, amount_claimed, created_at)
        VALUES (:tid, :cn, :url, 'DRAFT', :amt, NOW())
        RETURNING id
    """), {
        "tid": ticket_id, "cn": claim_number, "url": pdf_url, "amt": penalty,
    }).scalar()

    session.commit()
    logger.info("сгенерирована претензия %s по тикету %s", claim_number, ticket_id)
    return new_claim_id


def _render_pdf(html: str, name: str) -> Path:
    """HTML → PDF через WeasyPrint."""
    from weasyprint import HTML  # pip install weasyprint
    out = Path("/tmp") / f"{name}.pdf"
    HTML(string=html).write_pdf(str(out))
    return out


def _upload_to_s3(path: Path, key: str) -> str:
    """Загрузка PDF в S3-совместимое хранилище. Возвращает публичный URL."""
    import boto3  # pip install boto3
    s3 = boto3.client("s3")
    bucket = "road-monitor-claims"
    s3.upload_file(str(path), bucket, key)
    return f"s3://{bucket}/{key}"


# ----------------------------------------------------------------------
# 4. Уведомления
# ----------------------------------------------------------------------

def _notify_supplier_async(ticket_id: int) -> None:
    """Запуск Celery-задачи для отправки email/Telegram уведомлений."""
    from .tasks import notify_supplier
    notify_supplier.delay(ticket_id)


# ----------------------------------------------------------------------
# 5. APScheduler точка входа
# ----------------------------------------------------------------------

def setup_scheduler(session_factory):
    """Регистрация периодических задач."""
    from apscheduler.schedulers.background import BackgroundScheduler

    sched = BackgroundScheduler(timezone="Asia/Almaty")

    def _run_overdue_check():
        with session_factory() as session:
            n = process_overdue_tickets(session)
            if n:
                logger.warning("в OVERDUE переведено %d тикетов", n)

    sched.add_job(_run_overdue_check, "interval", hours=1, id="overdue_watcher")
    sched.start()
    return sched
