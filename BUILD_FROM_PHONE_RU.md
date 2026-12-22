# Сборка MobileAgent с телефона и в Google Colab

Основной способ сборки — GitHub Actions. Colab оставлен как запасной вариант.

## GitHub Actions
1. Открой репозиторий `GolosDushi`.
2. Перейди в **Actions**.
3. Выбери **Build MobileAgent APK**.
4. Запусти workflow или дождись автоматического запуска после push.
5. Скачай artifact `MobileAgent-debug-apk`.

## Google Colab
Выполни команды по отдельности:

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

Сессии Colab могут завершаться. Для постоянной истории исходников и повторяемой сборки используй GitHub.
