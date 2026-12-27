# Пакет выпуска prod

[Dev управляется из Komodo](../../docs/deploy.md). Для dev этот пакет не собирается и не устанавливается.

Для уже подготовленной ВМ prod используйте проверенный Git-коммит и Python 3.11+. Из корня репозитория выполните

```sh
out=$(mktemp -d)
python3 -I -B infra/ops/release/package.py prod "$out/prod.pyz"
python3 -m zipfile -l "$out/prod.pyz"
```

Сборщик читает объекты Git из HEAD либо `--ref <SHA>`. Сверьте состав и SHA-256 по доверенному каналу. Конфигурация площадки, реальные ключи и секреты в архив не входят.

На prod в `/etc/project-ops/site.json` нужны строковые поля `site` со значением `prod`, `hostname`, `ipv4`, `infra_sha` (40 символов утверждённой ревизии) и `disk_uuid` файловой системы данных. Владелец root, режим каталога `0700`, файла `0600`. Проверьте `/opt/project/prod` с Compose и закрытым окружением, `/var/lib/project-prod-deploy` с историей выпуска и подтверждённым образом PostgreSQL. Пакет не создаёт исходную БД и историю.

Установите проверенный файл как `/opt/project-ops/<sha256>.pyz` под root с правами `0600` в каталоге `0700`. Обёртка `/usr/local/sbin/project-prod-ops` запускает `/usr/bin/python3 -I -B /opt/project-ops/<sha256>.pyz prod "$@"`. Сохраните прежнюю версию до приёмки. Не меняйте `infra_sha` независимо от действующего выпуска.

[Выпуск, проверка диска, резервирование и восстановление prod](../../docs/deploy.md#проверка-prod).
