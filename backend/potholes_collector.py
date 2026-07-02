"""
potholes_collector.py
=====================
Сбор отметок дефектов дорожного покрытия из:
  - 2GIS Астана (через headless-парсинг публичной карты или партнёрский API)
  - eOtinish (обращения граждан по теме "дорога")
  - Гражданского портала самой системы

Запускается Celery beat'ом раз в час.
"""
from __future__ import annotations

import asyncio
import hashlib
import logging
import os
from dataclasses import dataclass
from datetime import datetime
from typing import Iterator

import httpx

logger = logging.getLogger(__name__)

# Границы Астаны для bbox-запроса
ASTANA_BBOX = {
    "min_lat": 51.040,
    "max_lat": 51.230,
    "min_lon": 71.330,
    "max_lon": 71.550,
}


@dataclass
class RawPothole:
    source: str
    external_id: str
    lat: float
    lon: float
    description: str
    photo_urls: list[str]
    reported_at: datetime
    severity: int = 3  # 1..5


# ----------------------------------------------------------------------
# 1. 2GIS Astana — headless Playwright парсер
# ----------------------------------------------------------------------

async def collect_2gis_potholes() -> list[RawPothole]:
    """
    Скрайпинг публичной карты 2GIS Астаны с отметками "плохая дорога".

    ВАЖНО: для production требуется официальное соглашение с 2GIS.
    Headless-парсинг следует использовать только для прототипа.
    """
    from playwright.async_api import async_playwright  # pip install playwright

    results: list[RawPothole] = []
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        ctx = await browser.new_context(locale="ru-RU")
        page = await ctx.new_page()

        # Перехватываем XHR'ы 2GIS — наши маркеры приходят отдельным API-запросом
        api_responses: list[dict] = []

        async def _on_response(resp):
            url = resp.url
            if "tiles/road_problem" in url or "user_marks" in url:
                try:
                    api_responses.append(await resp.json())
                except Exception:
                    pass

        page.on("response", _on_response)
        await page.goto("https://2gis.kz/astana", wait_until="networkidle")

        # Применяем слой "проблемы на дорогах" (UI-клик)
        # Селектор зависит от текущей версии 2GIS — может требовать корректировки.
        try:
            await page.click("button[data-layer='road_problems']", timeout=5000)
        except Exception:
            logger.warning("не нашли слой дорожных проблем — возможно, нужен авторизованный аккаунт")

        # Ждём загрузки карты Астаны + панорамирование, чтобы прогрузить все тайлы
        await page.evaluate(
            "window.dispatchEvent(new CustomEvent('zoomTo',"
            "{detail:{lat:51.13, lon:71.42, zoom:12}}))"
        )
        await page.wait_for_timeout(5000)

        await browser.close()

    # Разбор собранных JSON-ответов
    for resp in api_responses:
        for mark in (resp.get("result", {}).get("items") or []):
            point = mark.get("point", {})
            results.append(RawPothole(
                source="2gis",
                external_id=str(mark.get("id")),
                lat=point.get("lat"),
                lon=point.get("lon"),
                description=mark.get("comment") or "Дефект дорожного покрытия",
                photo_urls=[img["url"] for img in (mark.get("photos") or [])],
                reported_at=datetime.fromisoformat(mark["created_at"]),
                severity=mark.get("severity", 3),
            ))

    logger.info("2GIS: собрано %d отметок", len(results))
    return results


# ----------------------------------------------------------------------
# 2. eOtinish bridge — двунаправленный мост
# ----------------------------------------------------------------------

class EOtinishClient:
    """
    Клиент API eOtinish (ЦПР ГК РК).

    Используется для:
      - Создания заявки от имени гражданина (forward из нашего портала)
      - Получения новых обращений по теме "дороги" в Астане для нашей системы
    """

    BASE_URL = "https://api.eotinish.kz/v1"  # реальный URL уточняется в ЦПР ГК

    def __init__(self, api_key: str | None = None):
        self.api_key = api_key or os.environ["EOTINISH_API_KEY"]
        self.client = httpx.AsyncClient(
            headers={"Authorization": f"Bearer {self.api_key}"},
            timeout=30,
        )

    async def submit_citizen_request(
        self,
        citizen_iin: str,
        text: str,
        photos_base64: list[str],
        lat: float,
        lon: float,
    ) -> str:
        """
        Отправить обращение в eOtinish.
        Возвращает регистрационный номер обращения.
        """
        resp = await self.client.post(
            f"{self.BASE_URL}/requests",
            json={
                "applicantIin": citizen_iin,
                "category": "ROADS_QUALITY",
                "addresseeBin": "121040003217",  # пример: акимат г. Астана
                "subject": "Дефект дорожного покрытия",
                "text": text,
                "geo": {"lat": lat, "lon": lon},
                "attachments": [
                    {"contentBase64": b64, "mime": "image/jpeg"}
                    for b64 in photos_base64
                ],
            },
        )
        resp.raise_for_status()
        return resp.json()["registrationNumber"]

    async def fetch_new_road_complaints(self, since: datetime) -> list[RawPothole]:
        """Подтягиваем новые обращения по дорогам из eOtinish в нашу систему."""
        resp = await self.client.get(
            f"{self.BASE_URL}/requests",
            params={
                "category": "ROADS_QUALITY",
                "kato": "750000000",
                "since": since.isoformat(),
            },
        )
        resp.raise_for_status()
        out = []
        for r in resp.json().get("items", []):
            out.append(RawPothole(
                source="eotinish",
                external_id=r["id"],
                lat=r["geo"]["lat"],
                lon=r["geo"]["lon"],
                description=r["text"][:500],
                photo_urls=[a["url"] for a in r.get("attachments", [])],
                reported_at=datetime.fromisoformat(r["createdAt"]),
            ))
        return out

    async def close(self):
        await self.client.aclose()


# ----------------------------------------------------------------------
# 3. Сохранение в БД с дедупликацией
# ----------------------------------------------------------------------

def save_potholes(session, raw_items: list[RawPothole]):
    """
    Сохраняет ямы с дедупликацией по (source, external_id) и геопозиции.
    После INSERT — запускает workflow_engine.link_pothole_to_warranty.
    """
    from sqlalchemy import text
    from .workflow_engine import link_pothole_to_warranty

    saved_ids = []
    for p in raw_items:
        # Дедупликация по external_id
        existing = session.execute(text("""
            SELECT id FROM potholes WHERE source = :src AND external_id = :eid
        """), {"src": p.source, "eid": p.external_id}).scalar()
        if existing:
            continue

        # Неодедупликация: если в радиусе 5м уже есть отметка из другого источника
        # за последние 30 дней — помечаем как DUPLICATE
        dup_id = session.execute(text("""
            SELECT id FROM potholes
            WHERE status NOT IN ('RESOLVED')
              AND reported_at > NOW() - INTERVAL '30 days'
              AND ST_DWithin(location, ST_MakePoint(:lon, :lat)::geography, 5)
            LIMIT 1
        """), {"lon": p.lon, "lat": p.lat}).scalar()

        status = "DUPLICATE" if dup_id else "NEW"
        new_id = session.execute(text("""
            INSERT INTO potholes
              (source, external_id, location, reported_at, description, photo_urls, severity, status)
            VALUES (:src, :eid, ST_MakePoint(:lon, :lat)::geography, :ts, :desc, :photos, :sev, :status)
            RETURNING id
        """), {
            "src": p.source, "eid": p.external_id,
            "lon": p.lon, "lat": p.lat,
            "ts": p.reported_at,
            "desc": p.description,
            "photos": p.photo_urls,
            "sev": p.severity,
            "status": status,
        }).scalar()
        saved_ids.append(new_id)

        if status == "NEW":
            # Пытаемся связать с гарантийным договором
            link_pothole_to_warranty(session, new_id)

    session.commit()
    logger.info("сохранено %d новых отметок", len(saved_ids))
    return saved_ids


# ----------------------------------------------------------------------
# 4. Celery beat task
# ----------------------------------------------------------------------

# from celery import shared_task
# @shared_task(name="collect_potholes_hourly")
def collect_potholes_hourly():
    """Ежечасный сбор данных из всех источников."""
    from .db import SessionLocal

    loop = asyncio.new_event_loop()
    try:
        items_2gis = loop.run_until_complete(collect_2gis_potholes())

        eot = EOtinishClient()
        last_run = datetime.now().replace(minute=0, second=0, microsecond=0)
        items_eot = loop.run_until_complete(eot.fetch_new_road_complaints(since=last_run))
        loop.run_until_complete(eot.close())
    finally:
        loop.close()

    with SessionLocal() as session:
        save_potholes(session, items_2gis + items_eot)
