# RateAlert

## Запуск из IntelliJ IDEA

1. Распакуй архив.
2. Через **File → Open** открой **backend/pom.xml** и выбери **Open as Project**.
3. Выбери **JDK 21** в **File → Project Structure → Project SDK**. Если его нет, выбери **Download JDK**.
4. Дождись загрузки зависимостей Maven. При первом открытии нужен интернет.
5. Открой **src/main/java/ru/ratealert/BackendApplication.java** и нажми зелёный треугольник рядом с **main()**.

После старта откроется браузер. Ссылка также появится в окне Run рядом с надписью «Открыть RateAlert».
Нажми на странице «Загрузить курсы ЦБ». Для загрузки нужен доступ к сайту ЦБ.
Локальная база H2 запускается автоматически и сохраняет данные в папке `ratealert-data`.
Приложение выбирает свободный порт. Кнопка Stop в IDEA останавливает сервер.

## Вариант с PostgreSQL

Для демонстрации PostgreSQL используй Compose. В корне лежат `compose.yaml` и `.env.example`.
Скопируй `.env.example` в `.env`, запусти `docker compose up --build -d` и открой http://localhost:8080.
Compose активирует профиль `postgres`. Он хранит данные в отдельном томе. Данные H2 и PostgreSQL независимы.

## Код проекта

- `BackendApplication` запускает Spring Boot.
- `BrowserLauncher` открывает ссылку после запуска веб-сервера.
- `RateImport` загружает XML ЦБ и сохраняет курсы в базе.
- `RateController` отдаёт курсы и управляет порогами.
- `V1__init.sql` создаёт таблицы при первом запуске.
