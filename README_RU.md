# MobileAgent — автономный Android-агент

Проект заменяет прежнее приложение «Голос души» в этом репозитории. История старой версии сохранена в ветке `archive/golosdushi-before-agent`.

## Текущий этап: 1 — каркас и наблюдение за экраном

- Kotlin + Jetpack Compose.
- Главный экран агента, поле команды и журнал событий.
- Кнопка открытия браузера.
- Сервис Android Accessibility с ручным включением пользователем.
- Чтение видимого текста активного окна после предоставления разрешения.
- GitHub Actions собирает APK при push в `main` и `agent-rebuild`.

## Ограничения текущей версии

Это не завершённый автономный агент. Поле команды пока только записывает текст в журнал. Планировщик задач, локальная языковая модель, действия нажатия/ввода, цикл наблюдения и память будут реализованы следующими этапами. Приложение не обходит защищённые экраны и не получает root-доступ.

Сервис доступности включается вручную в настройках Android. Он предназначен для локального чтения интерфейса по команде пользователя. Не включайте его, если не доверяете приложению.

## Сборка APK через GitHub

1. Открой вкладку **Actions** в репозитории.
2. Запусти **Build MobileAgent APK** либо отправь commit в рабочую ветку.
3. Открой завершившийся запуск workflow.
4. В разделе **Artifacts** скачай `MobileAgent-debug-apk`.
5. Распакуй ZIP и установи `app-debug.apk` на телефон.

## Сборка через Google Colab

Colab используется только как дополнительная среда сборки/экспериментов; сессия может отключаться. Основная сборка проекта выполняется GitHub Actions.

```bash
!apt-get update -qq
!apt-get install -y openjdk-17-jdk unzip
!wget -q https://services.gradle.org/distributions/gradle-8.9-bin.zip -O /content/gradle.zip
!unzip -q /content/gradle.zip -d /content/
!git clone -b agent-rebuild https://github.com/ryhffhujjgg-web/GolosDushi.git /content/MobileAgent
%cd /content/MobileAgent
!/content/gradle-8.9/bin/gradle --no-daemon assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

```python
from google.colab import files
files.download('/content/MobileAgent/app/build/outputs/apk/debug/app-debug.apk')
```

## План разработки

1. Основа приложения и сервис доступности.
2. Безопасное управление Chrome: запуск, чтение элементов, нажатия и ввод с проверкой.
3. Планировщик задач и исполнитель действий.
4. Локальная GGUF-модель через llama.cpp.
5. Память задач, восстановление после остановки, голосовой ввод.
6. Тестирование на физическом телефоне и оптимизация расхода памяти/энергии.
