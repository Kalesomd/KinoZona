# Окружение KINO

## Spec Kit

В KINO установлен Spec Kit 1.5.0 с универсальной интеграцией. Проектные команды и шаблоны находятся в `.specify/`. Локальный CLI и его кэш лежат в `.local/`.

Из корня проекта проверь установку.

```sh
./.local/bin/specify version
./.local/bin/specify check
```

На другом компьютере с `uv` и Python 3.12 локальный CLI восстанавливается из официального пакета.

```sh
UV_CACHE_DIR="$PWD/.local/uv-cache" \
UV_TOOL_DIR="$PWD/.local/uv-tools" \
UV_TOOL_BIN_DIR="$PWD/.local/bin" \
uv tool install --python 3.12 'specify-cli==1.5.0'
```

Инициализация `.specify/` уже выполнена. Порядок работы с фичами описан в [AGENTS.md](AGENTS.md). [Официальная инструкция установки](https://github.github.io/spec-kit/installation.html).

## Android на этом Mac

Проверены Android Studio, встроенная Java 21.0.10, Android SDK Platform 36 и 37, Build Tools 36.0.0 и 37.0.0, а также ADB 37.0.0. Для терминальной сессии из корня KINO загрузи [scripts/android-env.sh](scripts/android-env.sh).

```sh
source scripts/android-env.sh
java -version
adb version
```

Скрипт использует существующие значения `JAVA_HOME` и `ANDROID_HOME`, если они заданы. Иначе он ищет JDK Android Studio и SDK в стандартных путях macOS. Версии Gradle, Android Gradle Plugin и `minSdk` фиксируются в плане первой фичи и в Gradle Wrapper при создании Android-модуля.
