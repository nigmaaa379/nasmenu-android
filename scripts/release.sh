#!/usr/bin/env bash
# Подписанные сборки на своём компьютере (без GitHub Actions):
#   bash scripts/release.sh 1.0.0            # Google Play (.aab) + RuStore (.apk и .aab) → dist/
#   bash scripts/release.sh 1.0.1 rustore    # только RuStore;  … play — только Google Play
# Ключ: ~/.nasmenu/nasmenu-release.jks (bash scripts/make-keystore.sh).
# ID проекта RuStore Push: NASMENU_RUSTORE_PROJECT_ID или файл ~/.nasmenu/rustore-project-id.
# Без него RuStore-сборка получает пуши через Firebase (если на телефоне есть сервисы Google).
set -euo pipefail
cd "$(dirname "$0")/.."

VERSION="${1:-}"
TARGET="${2:-all}"
if [ -z "$VERSION" ]; then echo "Использование: bash scripts/release.sh 1.0.0 [all|play|rustore]" >&2; exit 1; fi
case "$TARGET" in all|play|rustore) ;; *) echo "✗ Цель: all, play или rustore" >&2; exit 1 ;; esac

DIR="${NASMENU_SIGNING_DIR:-$HOME/.nasmenu}"
KEYSTORE="${NASMENU_KEYSTORE_FILE:-$DIR/nasmenu-release.jks}"
GRADLE_VERSION=8.11.1

# --- JDK и Android SDK -------------------------------------------------------------------------
if [ -z "${JAVA_HOME:-}" ]; then
  for home in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
              "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home" "/opt/android-studio/jbr"; do
    if [ -x "$home/bin/java" ]; then export JAVA_HOME="$home"; break; fi
  done
fi
if [ -z "${JAVA_HOME:-}" ] && ! command -v java >/dev/null 2>&1; then
  echo "✗ Не найден JDK. Установите Android Studio." >&2; exit 1
fi
if [ ! -f local.properties ]; then
  SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  if [ ! -d "$SDK" ]; then
    echo "✗ Android SDK не найден ($SDK). Откройте проект в Android Studio один раз — он поставит SDK." >&2; exit 1
  fi
  echo "sdk.dir=$SDK" > local.properties
fi

# --- Gradle (в репозитории нет обёртки — скачиваем нужную версию один раз) ---------------------
if command -v gradle >/dev/null 2>&1 && gradle --version 2>/dev/null | grep -q "Gradle $GRADLE_VERSION"; then
  GRADLE=gradle
else
  GRADLE="$DIR/gradle-$GRADLE_VERSION/bin/gradle"
  if [ ! -x "$GRADLE" ]; then
    echo "→ скачиваю Gradle $GRADLE_VERSION"
    mkdir -p "$DIR"
    curl -fsSL -o "$DIR/gradle.zip" "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"
    unzip -q -o "$DIR/gradle.zip" -d "$DIR" && rm "$DIR/gradle.zip"
  fi
fi

# --- Ключ подписи ------------------------------------------------------------------------------
if [ ! -f "$KEYSTORE" ]; then
  echo "✗ Нет ключа $KEYSTORE. Создайте: bash scripts/make-keystore.sh" >&2; exit 1
fi
if [ -z "${NASMENU_KEYSTORE_PASSWORD:-}" ]; then
  read -r -s -p "Пароль ключа подписи: " NASMENU_KEYSTORE_PASSWORD; echo
fi
export NASMENU_KEYSTORE_FILE="$KEYSTORE"
export NASMENU_KEYSTORE_PASSWORD
export NASMENU_KEY_PASSWORD="${NASMENU_KEY_PASSWORD:-$NASMENU_KEYSTORE_PASSWORD}"
export NASMENU_KEY_ALIAS="${NASMENU_KEY_ALIAS:-nasmenu}"
export NASMENU_VERSION_NAME="$VERSION"
# versionCode только растёт: ГГММДДЧЧ (UTC), например 26110514. Так же считает GitHub Actions.
export NASMENU_VERSION_CODE="${NASMENU_VERSION_CODE:-$(date -u +%y%m%d%H)}"

RUSTORE_ID="${NASMENU_RUSTORE_PROJECT_ID:-}"
if [ -z "$RUSTORE_ID" ] && [ -f "$DIR/rustore-project-id" ]; then RUSTORE_ID="$(tr -d '[:space:]' < "$DIR/rustore-project-id")"; fi

mkdir -p dist
if [ "${NASMENU_SKIP_TESTS:-0}" != 1 ]; then
  echo "→ тесты (пропустить: NASMENU_SKIP_TESTS=1)"
  "$GRADLE" :core:test :app:testDebugUnitTest --console=plain -q
  "$GRADLE" --stop >/dev/null 2>&1 || true   # освободить память перед R8
fi

if [ "$TARGET" != rustore ]; then
  echo "→ Google Play: $VERSION ($NASMENU_VERSION_CODE)"
  "$GRADLE" :app:bundleRelease --console=plain -q
  cp app/build/outputs/bundle/release/app-release.aab "dist/nasmenu-$VERSION-play.aab"
  cp app/build/outputs/mapping/release/mapping.txt "dist/mapping-$VERSION-play.txt" 2>/dev/null || true
fi

if [ "$TARGET" != play ]; then
  FLAGS=()
  if [ -n "$RUSTORE_ID" ]; then
    FLAGS=(-Pnasmenu.rustorePush=true "-Pnasmenu.rustoreProjectId=$RUSTORE_ID")
    echo "→ RuStore (RuStore Push, проект $RUSTORE_ID): $VERSION ($NASMENU_VERSION_CODE)"
  else
    echo "→ RuStore без RuStore Push (нет NASMENU_RUSTORE_PROJECT_ID): $VERSION ($NASMENU_VERSION_CODE)"
  fi
  "$GRADLE" :app:bundleRelease :app:assembleRelease ${FLAGS[@]+"${FLAGS[@]}"} --console=plain -q
  cp app/build/outputs/bundle/release/app-release.aab "dist/nasmenu-$VERSION-rustore.aab"
  cp app/build/outputs/apk/release/app-release.apk "dist/nasmenu-$VERSION-rustore.apk"
  cp app/build/outputs/mapping/release/mapping.txt "dist/mapping-$VERSION-rustore.txt" 2>/dev/null || true
fi

echo
echo "✓ Готово (versionCode $NASMENU_VERSION_CODE):"
ls -lh dist | grep -- "-$VERSION-" || true
echo "  Google Play → *-play.aab;  RuStore → *-rustore.apk (или .aab).  mapping-*.txt — для расшифровки падений."
