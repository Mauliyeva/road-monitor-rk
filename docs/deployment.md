# Развёртывание Road Monitor RK

## Локальный запуск прототипа

Прототип фронтенда — это один `index.html` файл без зависимостей.

```bash
cd road-monitor/prototype
python3 -m http.server 8080
```

Открыть `http://localhost:8080`.

Что показывает прототип:
- **8 договоров** по укладке асфальта в Астане с реальными улицами (пр. Кабанбай батыра, Республики, Туран, Мангилик Ел, Абая, Сыганак, Кошкарбаева, пр. Сарыарка) на сумму ~5.2 млрд ₸.
- **10 отметок ям** из «2GIS» и от граждан.
- **Auto-match**: ямы, попавшие на гарантийные участки, автоматически порождают заявки подрядчику.
- **Workflow**: смена статусов OPEN → IN_PROGRESS → RESOLVED; просрочка → OVERDUE.
- **Авто-претензии**: при OVERDUE генерируется PDF досудебной претензии для юриста.
- **Гражданская форма**: отметить дефект, прикрепить фото, отправить через eOtinish.

В прототипе данные mock'ированы JS-объектами — структура полностью соответствует таблицам `contracts`, `road_segments`, `potholes`, `warranty_tickets`, `pretrial_claims`. Подключение к реальному API goszakup — в файле `backend/goszakup_integration.py`.

---

## Production-развёртывание

### 1. Получение доступов

| Что | У кого | Срок |
|---|---|---|
| Токен goszakup GraphQL API | ГК «Центр Электронных Финансов», письмом на support@ecc.kz | ~2 недели |
| Партнёрский доступ к данным 2GIS | 2gis.kz, отдел B2B | ~3-4 недели |
| API eOtinish | ЦПР ГК РК, через интеграционную линю СЦЭР | ~6-8 недель |
| Соглашение об обмене данными с Акиматом Астаны | юр. отдел Акимата | переменный |

### 2. Инфраструктура (docker-compose минимум)

```yaml
version: "3.9"
services:
  postgres:
    image: postgis/postgis:15-3.4
    environment:
      POSTGRES_DB: roadmonitor
      POSTGRES_USER: rm
      POSTGRES_PASSWORD: ${DB_PASS}
    volumes:
      - pgdata:/var/lib/postgresql/data
      - ./backend/schema.sql:/docker-entrypoint-initdb.d/01-schema.sql
    ports: ["5432:5432"]

  redis:
    image: redis:7-alpine
    ports: ["6379:6379"]

  api:
    build: ./backend
    command: uvicorn app.main:app --host 0.0.0.0 --port 8000
    environment:
      DATABASE_URL: postgresql://rm:${DB_PASS}@postgres:5432/roadmonitor
      GOSZAKUP_TOKEN: ${GOSZAKUP_TOKEN}
      EOTINISH_API_KEY: ${EOTINISH_API_KEY}
      REDIS_URL: redis://redis:6379
    depends_on: [postgres, redis]

  worker:
    build: ./backend
    command: celery -A app.tasks worker --beat -l info
    environment: *api-env
    depends_on: [postgres, redis]

  web:
    image: nginx:alpine
    volumes: ["./prototype:/usr/share/nginx/html:ro"]
    ports: ["80:80"]

volumes:
  pgdata:
```

### 3. Первичная загрузка договоров

```bash
docker compose exec api python -m app.scripts.initial_sync --months 12
```

Запустит `goszakup_integration.sync_astana_road_contracts` для исторических данных за год.

### 4. Геопривязка договоров

Это нетривиальный шаг. Адрес из договора (например, «средний ремонт пр. Кабанбай батыра от пр. Туран до пр. Сарыарка») нужно превратить в `LineString`. Реализация:

1. Извлекаем имя улицы и опорные точки регулярками + NLP (spaCy для русского).
2. Геокодим имя улицы через Nominatim/Yandex/2GIS.
3. Подрезаем линию по опорным точкам.
4. Хранитель данных просматривает и подтверждает каждый сегмент через UI «инструмент геопривязки» (часть админки).

В production первые ~200-300 договоров делаются вручную или с верификацией.

### 5. Подключение пользователей

- Инспекторы Акимата и сотрудники подрядчиков — через корпоративный OIDC или egov.kz SSO.
- Граждане — через eGov mobile / простую регистрацию по ИИН + SMS.

### 6. Мониторинг

- Sentry для ошибок
- Grafana + Prometheus для метрик (количество заявок в день, среднее время устранения, доля просрочек по подрядчикам)
- Алерты юристу при появлении новой претензии

---

## Что НЕ входит в этот репозиторий, но потребуется в production

- React-frontend (прототип в `prototype/index.html` — single-page demo)
- Полная реализация FastAPI с моделями SQLAlchemy
- Тесты (pytest для backend, Playwright для E2E)
- CI/CD (GitHub Actions/GitLab CI)
- Подписание ЭЦП НУЦ РК для досудебных претензий
- Интеграция с «Судебным кабинетом» Верховного суда для подачи в суд

---

## Контакты для интеграций

- **goszakup**: support@ecc.kz, +7(7172) 73 55 15
- **eOtinish**: ЦПР ГК РК, https://egov.kz
- **2GIS Партнёрство**: partners@2gis.com
