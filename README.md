# RateAlert: курсы валют Банка России и уведомления

Веб-приложение и Telegram-бот: показывают курсы, историю и сообщают о достижении заданного порога.

## Участники

| ФИО | Группа |
|---|---|
| Цацин А. А. | 5130904/40103 |
| Короткевич М. А. | 5130904/40103 |
| Федоров В. В. | 5130904/40103 |

Репозиторий: https://github.com/KrrMaxim/RateAlert-CourseWork

## 1. Определение проблемы

Людям, которые путешествуют, получают или тратят деньги в иностранной валюте, приходится вручную проверять курс. Из-за этого легко пропустить выгодный момент и не заметить, как курс менялся за период.

## 2. Требования

### Пользовательские истории

1. **Когда** я планирую платёж в валюте, **я хочу** задать порог курса, **чтобы** получить уведомление и не проверять курс вручную.
2. **Когда** мне нужно быстро оценить ситуацию, **я хочу** посмотреть актуальный курс, **чтобы** не искать его на сторонних сайтах.
3. **Когда** я решаю, покупать ли валюту сейчас, **я хочу** видеть динамику за период, **чтобы** понимать, высокий сейчас курс или низкий.

### Оценки

- Аудитория: 10 000 пользователей в сутки.
- Срок хранения: 6 лет.

## 3. Технологии

| Часть | Решение |
|---|---|
| Backend | Java 21, Spring Boot 3.5.7, JdbcTemplate |
| База данных | PostgreSQL 16 (H2 в тестах и при запуске из IDE), миграции Flyway |
| UI | Веб-страница (HTML, JavaScript) и Telegram-бот |
| Внешняя зависимость | XML API Банка России |
| Уведомления | Подписки из бота приходят в Telegram, подписки с сайта на email (в демонстрации Mailpit) |
| Сборка | Maven, Docker Compose |

## 4. Архитектура и проектирование

### 4.1. Характер нагрузки

Это расчётная модель, а не результаты замеров. Приняты 20 запросов на пользователя в сутки и пик примерно в 13 раз выше среднего.

| Показатель | Значение |
|---|---|
| Запросов в сутки | 10 000 × 20 = 200 000 |
| Средняя / пиковая нагрузка | 2,3 / 30 RPS |
| Соотношение R/W | 90 / 10 (180 000 чтений, 20 000 записей) |

**Трафик** (5 КБ на чтение, 2 КБ на запись): 180 000 × 5 КБ + 20 000 × 2 КБ ≈ 940 МБ в сутки, в пике около 1,1 Мбит/с. Ежедневный импорт из ЦБ занимает десятки килобайт, 2 000 писем по 2 КБ дают около 4 МБ в сутки.

**Диск за 6 лет** (оценка с индексами):

| Данные | Расчёт | Объём |
|---|---|---|
| Курсы | 50 валют × 365 × 6 ≈ 110 тыс. × 150 Б | ≈ 16 МБ |
| Пользователи | 30 000 × 300 Б | ≈ 9 МБ |
| Подписки | 30 000 × 300 Б | ≈ 9 МБ |
| Уведомления | 2 000 в сутки × 365 × 6 ≈ 4,4 млн × 200 Б | ≈ 0,9 ГБ |

Основной объём занимает журнал уведомлений. С запасом под WAL и временные файлы выделяется 10 ГБ; резервные копии хранятся отдельно.

### 4.2. C4: System Context

```mermaid
flowchart TB
  user["Пользователь<br/>[Person]"]
  system["RateAlert<br/>[Software System]<br/>курсы, история, уведомления"]
  cbr["Банк России<br/>[External System]"]
  tg["Telegram<br/>[External System]"]
  smtp["Почтовый сервер<br/>[External System]"]

  user -->|"веб-интерфейс"| system
  user <-->|"команды и сообщения"| tg
  system <-->|"Bot API, HTTPS"| tg
  system -->|"запрос курсов, HTTPS/XML"| cbr
  system -->|"письма, SMTP"| smtp
  smtp -->|"email"| user
```

### 4.3. C4: Container

```mermaid
flowchart TB
  user["Пользователь<br/>[Person]"]
  subgraph ra["RateAlert"]
    web["Веб-интерфейс<br/>[HTML, JavaScript]"]
    api["Backend<br/>[Java 21, Spring Boot]<br/>REST, бот, планировщик,<br/>проверка порогов"]
    db[("База данных<br/>[PostgreSQL 16]")]
  end
  cbr["Банк России<br/>[External]"]
  tg["Telegram Bot API<br/>[External]"]
  mail["SMTP / Mailpit<br/>[External]"]

  user -->|"браузер"| web
  user <-->|"чат с ботом"| tg
  web <-->|"HTTP, JSON"| api
  api <-->|"JDBC"| db
  api -->|"HTTPS, XML"| cbr
  api <-->|"HTTPS"| tg
  api -->|"SMTP"| mail
```

### 4.4. Контракты API и время отклика

Базовый путь `/api`. Значения p95 — проектные цели при нагрузке до 30 RPS, нагрузочным тестом они не проверялись.

| Метод и путь | Вход | Ответ и ошибки | p95 |
|---|---|---|---|
| `POST /auth/register` | `email`, `password` (8–128 символов) | 201; 400, 409 | 500 мс |
| `POST /auth/login` | `email`, `password` | 204 и сессия; 400, 401 | 500 мс |
| `GET /auth/me` | сессия | 200; 401 | 200 мс |
| `POST /auth/logout` | сессия | 204 | 200 мс |
| `GET /rates` | — | 200, последние курсы | 200 мс |
| `GET /rates/{code}` | код валюты | 200; 404 | 200 мс |
| `GET /rates/{code}/history` | `from`, `to` (ISO, до 6 лет) | 200; 400 | 300 мс |
| `GET /subscriptions` | сессия | 200, свои подписки; 401 | 200 мс |
| `POST /subscriptions` | `code`, `threshold`, `direction` | 201; 400, 401 | 300 мс |
| `DELETE /subscriptions/{id}` | сессия | 204 (чужая запись не удаляется); 401 | 300 мс |
| `GET /notifications` | сессия | 200, до 100 записей; 401 | 200 мс |
| `POST /sync` | — | 200, `{"imported": N}`; 502, 503 | 15 с |

Пороги включительные: `above` — курс не ниже порога, `below` — не выше.

Команды бота (цель p95 — 500 мс от получения до отправки ответа):

| Команда | Действие |
|---|---|
| `/start`, `/help` | справка |
| `/rate USD`, `/rate USD EUR` | курс в рублях или кросс-курс |
| `/history USD 30` | динамика за 1–365 дней (по умолчанию 7) |
| `/subscribe USD 90 above` | создать подписку |
| `/list`, `/unsubscribe 1` | список и удаление своих подписок |

### 4.5. Схема базы данных

```mermaid
erDiagram
  currencies ||--o{ rates : has
  currencies ||--o{ subscriptions : watched
  currencies ||--o{ notifications : about
  users |o--o{ subscriptions : owns
  subscriptions ||--o{ notifications : produces

  currencies {
    varchar code PK
    text name
  }
  rates {
    varchar code PK, FK
    date rate_date PK
    numeric value
  }
  users {
    bigint id PK
    varchar email UK
    varchar password_hash
    timestamptz created_at
  }
  subscriptions {
    bigint id PK
    varchar code FK
    numeric threshold
    varchar direction
    boolean notified
    bigint chat_id
    varchar email
    bigint user_id FK
  }
  notifications {
    bigint id PK
    bigint subscription_id FK
    varchar code FK
    numeric rate_value
    timestamptz created_at
  }
```

**Почему схема рассчитана на требуемую нагрузку:**

- Первичный ключ `rates(code, rate_date)` покрывает выборку истории по валюте и диапазону дат и не даёт дублировать котировки.
- Индекс `subscriptions(user_id, id)` отдаёт подписки пользователя без полного просмотра таблицы.
- Индекс `notifications(subscription_id)` ускоряет соединение с подписками.
- Курсы и подписки занимают десятки мегабайт и помещаются в кэш PostgreSQL.

**Известные ограничения:** текущие курсы и проверка порогов вычисляются оконной функцией по всей истории, а для поиска подписок по `chat_id` нет индекса. Если нагрузочный тест не подтвердит цели, следующие шаги — таблица `latest_rates` и индекс `subscriptions(chat_id, id)`.

### 4.6. Масштабирование при росте в 10 раз

Нагрузка: 100 000 пользователей, 2 млн запросов в сутки, в среднем 23 RPS и до 300 RPS в пике

```mermaid
flowchart TB
  client["Браузеры"] --> lb["Балансировщик"]
  lb --> api1["API 1"]
  lb --> api2["API 2..N"]
  api1 & api2 --> redis[("Redis:<br/>кэш и сессии")]
  api1 & api2 --> primary[("PostgreSQL primary")]
  api1 & api2 -->|чтение| replica[("Read replica")]
  primary -.репликация.-> replica
  scheduler["Один планировщик"] --> primary
  scheduler --> queue["Очередь уведомлений"]
  queue --> workers["Воркеры отправки"]
  workers --> out["Telegram и SMTP"]
  bot["Один получатель<br/>команд бота"] --> primary
```


## 5. Кодирование и отладка

Код хранится в Git, доработки объединялись через ветки и pull request. Коммиты делали все участники команды

## 6. Тестирование

Нужны JDK 21 и Maven:

```bash
mvn -f backend/pom.xml clean test
```

Без локального Maven (Git Bash):

```bash
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd)/backend:/build" -w /build \
  maven:3.9.9-eclipse-temurin-21 mvn -B clean test
```

Отчёт о покрытии JaCoCo: `backend/target/site/jacoco/index.html`. Тесты также выполняются при сборке Docker-образа.

### Unit-тесты

Проверяют границы порогов «выше» и «ниже» и повторное взведение подписки, разбор XML ЦБ и деление на номинал, расчёт динамики и кросс-курса, команды бота, контроллер, планировщик и отправку в Telegram.

### Интеграционный тест

```bash
mvn -f backend/pom.xml -Dtest=SubscriptionIntegrationTest test
```

`SubscriptionIntegrationTest` покрывает историю 1. Он поднимает Spring Boot на свободном порту с H2 и Flyway, локальный SMTP-сервер GreenMail и заглушку Банка России:

1. регистрирует пользователя и выполняет вход;
2. при курсе 85 создаёт порог USD не ниже 90;
3. дважды импортирует курс 92;
4. проверяет, что создано ровно одно уведомление и получено одно письмо;
5. проверяет, что второй пользователь не видит и не может удалить чужую подписку.

Telegram в этом тесте заменён заглушкой, PostgreSQL не используется.

## 7. Сборка и запуск

Нужен Docker с Compose. В Git Bash из корня репозитория:

```bash
test -f .env || cp .env.example .env
docker compose up --build -d
docker compose logs -f backend
```

- Приложение: http://localhost:8080
- Тестовая почта (Mailpit): http://localhost:8025
- Остановка: `docker compose down`

Для бота до запуска укажите в `.env` значения `TELEGRAM_BOT_TOKEN` и `TELEGRAM_BOT_USERNAME` (выдаёт @BotFather). Без них веб-версия работает. Файл `.env` не коммитится.

Для загрузки истории за 6 лет задайте `RATEALERT_HISTORY_ON_STARTUP=true`. Планировщик забирает курсы ежедневно в 18:00 по Москве.

**Проверка сценария в вебе:** нажмите «Загрузить курсы ЦБ», зарегистрируйтесь, создайте порог «не ниже» меньше текущего курса и снова загрузите курсы. Уведомление появится на странице и в Mailpit.

**Проверка в боте:** `/subscribe USD 1 above`, затем «Загрузить курсы ЦБ» на странице.
