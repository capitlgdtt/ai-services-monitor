# AI Services Monitor

AI Services Monitor собирает публичные тарифы и каталоги моделей AI-сервисов и сохраняет их историю. Дашборд позволяет сравнивать цены, просматривать изменения за период и выгружать наблюдения вместе с датами и источниками.

[Дашборд](https://capitlgdtt.github.io/ai-services-monitor/) · [Автоматический сбор](https://github.com/capitlgdtt/ai-services-monitor/actions/workflows/collect.yml) · [Проверки проекта](https://github.com/capitlgdtt/ai-services-monitor/actions/workflows/verify.yml)

## Возможности

- История присутствия моделей в каталогах и опубликованных цен входных и выходных токенов.
- Сравнение двух сервисов и изменений между снимками одного сервиса.
- Фильтры по сервисам, модели и датам UTC.
- Пересчёт USD/RUB по официальному курсу Банка России на выбранную дату.
- Учёт подписок и тарифов за запрос, единицу изображения и стандартную генерацию.
- Выгрузка показанной выборки в CSV и JSON.
- Классификация описаний и сводки изменений через локальную LLM в серверном режиме.
- Автоматический сбор, обработка ошибок и метрики состояния сервисов.

Сравниваются совпадающие полные идентификаторы моделей с известной ценой в совместимых единицах. Дата и источник сопровождают каждое наблюдение. Ноль обозначает опубликованный бесплатный тариф, пустая цена — отсутствие известной ставки.

## Источники данных

| Источник | Содержимое |
| --- | --- |
| OpenRouter | Каталог моделей, входные и выходные токенные цены, плата за запрос |
| DeepInfra | Активные публичные модели, токенные тарифы и тарифы генерации изображений |
| Veselo | Рублёвые токенные тарифы из HTML-документации |
| Hugging Face | Ежемесячная стоимость PRO Account |
| Models.dev | Справочные тарифы OpenAI, Anthropic, Google, Mistral, Cohere, Together AI, Fireworks AI и xAI |

Полнота каталога и условия тарификации зависят от источника. Виды наблюдений и правила сопоставления описаны в [технической спецификации](docs/technical-spec.md).

## Архитектура

Проект использует Java 21, Spring Boot 4.2, Gradle, PostgreSQL, Kafka, Redis, Flyway и Resilience4j.

| Модуль | Назначение |
| --- | --- |
| `ingestion-service` | Получение данных из JSON API и HTML, проверка robots.txt и публикация задач в Kafka |
| `processing-service` | Нормализация цен, транзакционная запись снимков и обработка повторной доставки |
| `analytics-service` | REST API, дашборд, экспорт, валютные расчёты и LLM-интеграция |
| `shared-contracts` | Формат задач и общие контракты |

PostgreSQL хранит историю наблюдений, Redis кеширует временные ряды. Actuator и Prometheus предоставляют метрики. [Решение о хранении и доставке наблюдений](docs/adr/0001-observation-pipeline.md).

## Развёртывание

### GitHub Actions и Pages

Сбор запускается в 00:17, 06:17, 12:17 и 18:17 UTC. Резервная почасовая проверка запускает сбор при незакрытом окне. Дашборд GitHub Pages показывает свежесть по каждому источнику и журнал запусков. История сохраняется в контрольных точках PostgreSQL.

Статический дашборд читает опубликованные наблюдения и формирует выгрузки в браузере. Сводки рассчитываются по снимкам, классификации отображаются при наличии сохранённого результата. Серверный режим предоставляет API и обработку запросов к LLM.

[Настройка расписания, публикации и восстановления истории](docs/github-actions.md).

### Docker Compose

Нужны JDK 21 и Docker с поддержкой Linux-контейнеров. Команды для PowerShell из корня репозитория:

```powershell
java -version
$env:POSTGRES_HOST_PORT = "15432"
.\gradlew.bat build
docker compose --profile apps --profile llm up -d --build --wait
```

Переменная `JAVA_HOME` должна указывать на установленный JDK 21. Gradle собирает JAR-файлы и выполняет тесты с изолированной PostgreSQL. Профиль `apps` запускает сервисы и Prometheus, профиль `llm` добавляет локальную модель Qwen2.5-1.5B-Instruct. При загрузке модели требуется доступ к Hugging Face.

Для запуска только сбора и аналитики задайте `$env:MONITOR_LLM_AUTO_CLASSIFY="false"` и используйте профиль `apps`.

| Интерфейс | Адрес |
| --- | --- |
| Дашборд | [localhost:8083](http://localhost:8083/) |
| Swagger UI | [localhost:8083/swagger.html](http://localhost:8083/swagger.html) |
| OpenAPI | [localhost:8083/openapi.yaml](http://localhost:8083/openapi.yaml) |
| Prometheus | [localhost:19090](http://localhost:19090/targets) |

В Compose сбор выполняется при старте ingestion и каждые шесть часов UTC. `MONITOR_COLLECTION_CRON` задаёт расписание в формате Spring cron, `MONITOR_COLLECTION_ON_STARTUP` управляет стартовым сбором. На одну базу рассчитан один экземпляр планировщика ingestion.

Команда `docker compose --profile apps --profile llm stop` останавливает сервисы. История сохраняется в именованном томе PostgreSQL.

### Запуск из IDE

Запустите инфраструктуру командой `docker compose up -d --wait`. Задайте `DB_URL=jdbc:postgresql://localhost:15432/monitor` в окружении processing и analytics, если PostgreSQL опубликован на порту 15432. Запустите каждый сервис в отдельном терминале, начиная с processing, который применяет миграции Flyway:

```powershell
.\gradlew.bat :processing-service:bootRun
.\gradlew.bat :ingestion-service:bootRun
.\gradlew.bat :analytics-service:bootRun
```

## API и данные

REST API предоставляет сбор по источнику, историю снимков, изменения, межсервисное сравнение, ряды за период и экспорт. Поля и параметры запросов описаны в [OpenAPI](analytics-service/src/main/resources/static/openapi.yaml).

Ответ 202 на запрос сбора означает подтверждение публикации задачи в Kafka. Завершение обработки проверяется по UUID снимка в истории сервиса. Повтор задачи с тем же UUID сохраняет первый записанный результат.

[Версионированный набор наблюдений](data/2026-12-01/README.md) используется для инициализации истории в Actions. Для выгрузки базы работающего Compose в пустой каталог выполните `python scripts/export_dataset.py data/export`.

## Проверки

- `.\gradlew.bat build` — сборка, модульные тесты, PostgreSQL Testcontainers и WireMock.
- `.\scripts\smoke.ps1` — сквозная проверка Kafka, истории и изменений через API. Создаёт синтетические наблюдения `demo-ai` с источником `fixture`.
- `node scripts/dashboard-smoke.mjs` — проверка фильтров, курса и скачивания CSV/JSON в Microsoft Edge. Нужен Node.js 22 или выше и наполненный серверный дашборд. `ANALYTICS_URL` позволяет указать адрес GitHub Pages.
- `python scripts/test_actions_state.py` — проверка хранения контрольных точек при задержке индексации артефактов GitHub.

[Протокол исследования удобства](docs/usability-study.md) описывает пользовательские задания и расчёт SUS.
