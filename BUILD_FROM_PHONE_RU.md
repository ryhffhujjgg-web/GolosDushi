# Сборка MobileAgent с телефона и в Google Colab

Основной способ сборки — GitHub Actions. Рабочая ветка — `agent-rebuild`.

## GitHub Actions

1. Откройте репозиторий `GolosDushi`.
2. Перейдите в **Actions** и выберите **Build MobileAgent APK**.
3. Откройте последний запуск для ветки `agent-rebuild`.
4. Дождитесь статуса **Success** у всего workflow.
5. В разделе **Artifacts** скачайте `MobileAgent-4.0.0-APK`.
6. Распакуйте ZIP и установите `app-debug.apk`.

Не устанавливайте артефакт из неуспешного или промежуточного запуска.

## Google Colab

Выполните команды по отдельности:

```bash
!apt-get update -qq
!apt-get install -y openjdk-17-jdk unzip
!wget -q https://services.gradle.org/distributions/gradle-8.9-bin.zip -O /content/gradle.zip
!unzip -q /content/gradle.zip -d /content/
!git clone -b agent-rebuild https://github.com/ryhffhujjgg-web/GolosDushi.git /content/MobileAgent
%cd /content/MobileAgent
!/content/gradle-8.9/bin/gradle --no-daemon assembleDebug
```

Скачать APK:

```python
from google.colab import files
files.download('/content/MobileAgent/app/build/outputs/apk/debug/app-debug.apk')
```

Colab-сессия может завершиться; сохраняйте исходники в GitHub.
