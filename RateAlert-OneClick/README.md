Запуск из IntelliJ IDEA

1. Распаковать архив.
2. Через **File → Open** открыть **backend/pom.xml** и выбрать **Open as Project**.
3. Выбрать **JDK 21** в **File → Project Structure → Project SDK**. Если его нет, то **Download JDK**.
4. Дождаться загрузки зависимостей Maven.
5. Открыть **src/main/java/ru/ratealert/BackendApplication.java** и запустить.

После старта откроется браузер. Ссылка также появится в окне Run рядом с надписью «Открыть RateAlert».
Нажать на странице «Загрузить курсы ЦБ». Для загрузки нужен доступ к сайту ЦБ.
Локальная база H2 запускается автоматически и сохраняет данные в папке `ratealert-data`.
Приложение выбирает свободный порт. Кнопка Stop в IDEA останавливает сервер.

## Вариант с PostgreSQL

Для демонстрации PostgreSQL использовать Compose. В корне лежат `compose.yaml` и `.env.example`.
Скопировать `.env.example` в `.env`, запустить `docker compose up --build -d` и открыть http://localhost:8080.
Compose активирует профиль `postgres`. Он хранит данные в отдельном томе. Данные H2 и PostgreSQL независимы.

## Код проекта

- `BackendApplication` запускает Spring Boot.
- `BrowserLauncher` открывает ссылку после запуска веб-сервера.
- `RateImport` загружает XML ЦБ и сохраняет курсы в базе.
- `RateController` отдаёт курсы и управляет порогами.
- `V1__init.sql` создаёт таблицы при первом запуске.
