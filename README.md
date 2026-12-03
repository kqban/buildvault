# BuildVault — учёт игровых сборок и артефактов

Курсовое веб-приложение для хранения версий игр и связанных с ними файлов. Пользователи создают команды, ведут проекты и сборки. Файлы команды закрыты для посторонних; отдельную версию можно опубликовать в общей ленте.

## Запуск

Понадобится запущенный Docker Desktop. Откройте папку проекта в PowerShell и выполните:

```powershell
docker compose up -d --build
```

Откройте [http://localhost:51847](http://localhost:51847). При первом запуске приложение создаст таблицы в PostgreSQL. Войти можно под `admin` / `admin` или зарегистрировать нового пользователя. Создатель команды становится её администратором и может добавлять участников, проекты, сборки и файлы.

Для разработки в IntelliJ IDEA нужен JDK 21: запустите базу командой `docker compose up -d --wait db`, задайте `$env:DB_URL='jdbc:postgresql://localhost:51848/builds'`, затем запустите приложение командой `.\gradlew.bat bootRun`.

## Проверка

Для запуска тестов в папке проекта выполните:

```powershell
docker compose --profile test up -d test-db
$env:TEST_DB_URL='jdbc:postgresql://localhost:51849/tracker_test'
$env:TEST_DB_USER='tracker'
$env:TEST_DB_PASSWORD='tracker'
.\gradlew.bat test
```

## Остановка

Выполните `docker compose down`. Если приложение запущено через `bootRun`, сначала остановите его сочетанием `Ctrl+C`. Данные PostgreSQL сохраняются в Docker volume, загруженные файлы — в папке `data/artifacts`.
