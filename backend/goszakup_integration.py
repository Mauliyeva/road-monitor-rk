"""
goszakup_integration.py
========================
Клиент GraphQL API Портала государственных закупок РК (v3).

Назначение: выгрузка лотов, объявлений и договоров по дорожным работам
(укладка асфальта, ремонт дорожного покрытия) в Астане за заданный период.

Документация: https://goszakup.gov.kz/ru/developer/ows_v3
GraphQL schema: https://ows.goszakup.gov.kz/help/v3/schema/

Авторизация: токен запрашивается у ГК "Центр электронных финансов".
"""

from __future__ import annotations

import os
import logging
from dataclasses import dataclass, asdict
from datetime import date, datetime, timedelta
from typing import Iterator, Any

import httpx  # pip install httpx

logger = logging.getLogger(__name__)

GOSZAKUP_ENDPOINT = "https://ows.goszakup.gov.kz/v3/graphql"

# КАТО Астаны (с 2019 г.). До 2019 г. использовался 710000000 (Акмолинская обл./Астана).
# Для исторических данных запрашиваем оба кода.
KATO_ASTANA = ["750000000", "710000000"]

# Ключевые слова для отбора дорожных работ по укладке асфальта.
ASPHALT_KEYWORDS_RU = [
    "укладка асфальта",
    "асфальтобетон",
    "дорожное покрытие",
    "ремонт дорог",
    "капитальный ремонт улиц",
    "средний ремонт автомобильных дорог",
]

# Статусы договоров (см. справочник /v3/refs/ref_contract_status):
# 350 — Заключённый
# 360 — Исполнен
# 370 — Расторгнут
ACTIVE_CONTRACT_STATUSES = [350, 360]


# ------------------------------------------------------------------------
# DTOs
# ------------------------------------------------------------------------

@dataclass
class Contract:
    id: int
    contract_number: str
    sign_date: date | None
    end_date: date | None
    customer_bin: str | None
    customer_name: str | None
    supplier_bin: str | None
    supplier_name: str | None
    total_sum: float
    name_ru: str
    status_id: int
    raw: dict[str, Any]

    @property
    def looks_like_asphalt(self) -> bool:
        name = (self.name_ru or "").lower()
        return any(kw in name for kw in ASPHALT_KEYWORDS_RU)


# ------------------------------------------------------------------------
# Клиент
# ------------------------------------------------------------------------

class GoszakupClient:
    """Тонкий клиент-обёртка над GraphQL endpoint goszakup."""

    def __init__(self, token: str | None = None, timeout: float = 60.0):
        self.token = token or os.environ.get("GOSZAKUP_TOKEN")
        if not self.token:
            raise RuntimeError(
                "Не задан токен авторизации goszakup. "
                "Установите переменную окружения GOSZAKUP_TOKEN или передайте token=..."
            )
        self._client = httpx.Client(
            timeout=timeout,
            headers={
                "Content-Type": "application/json",
                "Authorization": f"Bearer {self.token}",
            },
        )

    def close(self):
        self._client.close()

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.close()

    def _post(self, query: str, variables: dict) -> dict:
        resp = self._client.post(
            GOSZAKUP_ENDPOINT,
            json={"query": query, "variables": variables},
        )
        resp.raise_for_status()
        data = resp.json()
        if "errors" in data:
            raise RuntimeError(f"GraphQL errors: {data['errors']}")
        return data

    # -------- Договоры --------

    def iter_road_contracts(
        self,
        date_from: date,
        date_to: date,
        kato_codes: list[str] = KATO_ASTANA,
        page_size: int = 50,
    ) -> Iterator[Contract]:
        """
        Итерация по договорам на дорожные работы в указанной локации за период.

        Реализует пагинацию через cursor `after = lastId` из `extensions.pageInfo`.
        """
        query = """
        query Contracts($limit: Int, $after: Int, $filter: ContractFiltersInput!) {
          Contract(limit: $limit, after: $after, filters: $filter) {
            id
            contractNumber
            signDate
            faktTradeMethodsId
            refContractStatusId
            customerBin
            customerNameRu
            supplierBiin
            supplierNameRu
            contractSum
            descriptionRu
            crdate
            lastUpdateDate
          }
        }
        """
        last_id: int | None = None
        seen = 0
        while True:
            variables = {
                "limit": page_size,
                "after": last_id,
                "filter": {
                    "signDate": [date_from.isoformat(), date_to.isoformat()],
                    "refContractStatusId": ACTIVE_CONTRACT_STATUSES,
                    # На уровне договора прямого фильтра по КАТО нет —
                    # фильтруем после получения через subject/customer.
                },
            }
            data = self._post(query, variables)
            items = data["data"]["Contract"]
            if not items:
                break
            for it in items:
                c = Contract(
                    id=it["id"],
                    contract_number=it.get("contractNumber") or "",
                    sign_date=_parse_date(it.get("signDate")),
                    end_date=None,  # endDate — отдельный запрос к contractUnits
                    customer_bin=it.get("customerBin"),
                    customer_name=it.get("customerNameRu"),
                    supplier_bin=it.get("supplierBiin"),
                    supplier_name=it.get("supplierNameRu"),
                    total_sum=float(it.get("contractSum") or 0),
                    name_ru=it.get("descriptionRu") or "",
                    status_id=it.get("refContractStatusId") or 0,
                    raw=it,
                )
                if not c.looks_like_asphalt:
                    continue
                # Дополнительная фильтрация по локации:
                # для строгого ограничения "только Астана" нужен второй запрос
                # к Subject(biin = customer_bin) и проверка address.katoCode.
                if not self._customer_in_kato(c.customer_bin, kato_codes):
                    continue
                seen += 1
                yield c

            page_info = data.get("extensions", {}).get("pageInfo", {})
            if not page_info.get("hasNextPage"):
                break
            last_id = page_info.get("lastId")
            if last_id is None:
                break

        logger.info("iter_road_contracts: получено %d подходящих договоров", seen)

    # -------- Заказчик: проверка локации --------

    def _customer_in_kato(self, bin_: str | None, kato_codes: list[str]) -> bool:
        """Сверяет КАТО регистрации заказчика с допустимыми."""
        if not bin_:
            return False
        query = """
        query Sub($bin: String!) {
          Subject(filters: {bin: $bin}, limit: 1) {
            pid
            Addresses { katoCode addressRu }
          }
        }
        """
        try:
            data = self._post(query, {"bin": bin_})
            subjects = data["data"]["Subject"]
            if not subjects:
                return False
            for addr in (subjects[0].get("Addresses") or []):
                if str(addr.get("katoCode") or "").startswith(("75", "71")):
                    return True
            return False
        except Exception as e:
            logger.warning("Не удалось проверить КАТО для BIN=%s: %s", bin_, e)
            # При ошибке — лучше включить и потом отфильтровать вручную, чем потерять
            return True

    # -------- Лоты --------

    def fetch_lots_for_announce(self, number_anno: str) -> list[dict]:
        """Получает лоты по номеру объявления (полезно для деталей по предметам закупки)."""
        query = """
        query Lots($number: String!) {
          Lots(filters: {numberAnno: $number}, limit: 100) {
            id
            lotNumber
            nameRu
            descriptionRu
            count
            amount
            refTradeMethodsId
            customerBin
            customerNameRu
            DeliveryPlaces { fullDeliveryPlaceNameRu refKatoCode }
          }
        }
        """
        data = self._post(query, {"number": number_anno})
        return data["data"]["Lots"]


# ------------------------------------------------------------------------
# Утилиты
# ------------------------------------------------------------------------

def _parse_date(s: str | None) -> date | None:
    if not s:
        return None
    try:
        return datetime.fromisoformat(s.replace(" ", "T")[:19]).date()
    except ValueError:
        return None


# ------------------------------------------------------------------------
# Сервис ETL: выгрузка + сохранение в БД
# ------------------------------------------------------------------------

def sync_astana_road_contracts(db_session, year_back: int = 1):
    """
    Главная точка входа для Celery beat: раз в сутки тянуть свежие договоры.

    db_session — объект SQLAlchemy Session.
    """
    from .models import ContractORM  # SQLAlchemy модель — см. schema.sql

    date_to = date.today()
    date_from = date_to - timedelta(days=365 * year_back)

    with GoszakupClient() as gz:
        for c in gz.iter_road_contracts(date_from, date_to):
            existing = db_session.query(ContractORM).filter_by(gz_contract_id=c.id).one_or_none()
            if existing:
                # Обновляем только волатильные поля
                existing.total_sum = c.total_sum
                existing.status = _status_to_text(c.status_id)
                existing.raw_jsonb = c.raw
            else:
                db_session.add(ContractORM(
                    gz_contract_id=c.id,
                    contract_number=c.contract_number,
                    sign_date=c.sign_date,
                    end_date=c.end_date,
                    warranty_months=_extract_warranty_months(c.raw),
                    customer_bin=c.customer_bin,
                    customer_name=c.customer_name,
                    supplier_bin=c.supplier_bin,
                    supplier_name=c.supplier_name,
                    total_sum=c.total_sum,
                    status=_status_to_text(c.status_id),
                    raw_jsonb=c.raw,
                ))
        db_session.commit()


def _status_to_text(status_id: int) -> str:
    return {350: "ACTIVE", 360: "COMPLETED", 370: "TERMINATED"}.get(status_id, "UNKNOWN")


def _extract_warranty_months(raw_contract: dict) -> int:
    """
    Извлекает срок гарантии из текста договора.
    На уровне открытого API срок гарантии отдельным полем не выгружается —
    обычно содержится в PDF договора (см. поле `File` в Contract).

    Здесь — заглушка с деволтом по СНиП РК (для асфальтобетона — 36 мес).
    В production: парсить PDF через pdfplumber + regex на "гарант".
    """
    # TODO: pdfplumber.open(raw_contract['File']['filepath'])
    return 36


# ------------------------------------------------------------------------
# CLI для ручного запуска
# ------------------------------------------------------------------------

if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    with GoszakupClient() as gz:
        date_to = date.today()
        date_from = date_to - timedelta(days=365)
        count = 0
        total_sum = 0
        for c in gz.iter_road_contracts(date_from, date_to):
            count += 1
            total_sum += c.total_sum
            print(f"  • {c.contract_number}  {c.supplier_name}  {c.total_sum:,.0f} ₸")
            print(f"    {c.name_ru[:120]}")
        print()
        print(f"Итого договоров на укладку асфальта в Астане: {count}")
        print(f"Общая сумма: {total_sum:,.0f} ₸")
