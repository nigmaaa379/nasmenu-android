#!/usr/bin/env bash
# Ключ подписи релизов НаСмену — создаётся ОДИН раз и хранится вечно.
#   bash scripts/make-keystore.sh
# Потеря ключа = невозможность обновлять приложение в RuStore. Сделайте резервные копии (см. вывод).
set -euo pipefail

DIR="${NASMENU_SIGNING_DIR:-$HOME/.nasmenu}"
KEYSTORE="$DIR/nasmenu-release.jks"
ALIAS="${NASMENU_KEY_ALIAS:-nasmenu}"

find_keytool() {
  if command -v keytool >/dev/null 2>&1 && keytool -help >/dev/null 2>&1; then echo keytool; return; fi
  for home in "${JAVA_HOME:-}" "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
              "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
              "/opt/android-studio/jbr" "$HOME/android-studio/jbr"; do
    if [ -n "$home" ] && [ -x "$home/bin/keytool" ]; then echo "$home/bin/keytool"; return; fi
  done
  echo "✗ keytool не найден. Установите Android Studio или JDK 17+ и повторите." >&2
  exit 1
}

if [ -f "$KEYSTORE" ]; then
  echo "✓ Ключ уже есть: $KEYSTORE — новый не создаю (иначе обновления в магазинах не примут)."
  exit 0
fi

KEYTOOL="$(find_keytool)"
mkdir -p "$DIR"
chmod 700 "$DIR"

echo "Придумайте пароль ключа (не меньше 12 символов) и сохраните его в менеджер паролей."
read -r -s -p "Пароль: " PASSWORD; echo
read -r -s -p "Ещё раз: " PASSWORD2; echo
if [ "$PASSWORD" != "$PASSWORD2" ]; then echo "✗ Пароли не совпадают" >&2; exit 1; fi
if [ "${#PASSWORD}" -lt 12 ]; then echo "✗ Пароль короче 12 символов" >&2; exit 1; fi

# PKCS12: пароль хранилища и ключа один и тот же.
"$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=NaSmenu, O=NaSmenu, L=Moscow, C=RU" \
  -storepass "$PASSWORD" -keypass "$PASSWORD" >/dev/null
chmod 600 "$KEYSTORE"
base64 < "$KEYSTORE" | tr -d '\n' > "$KEYSTORE.b64"
chmod 600 "$KEYSTORE.b64"

echo
echo "✓ Ключ создан: $KEYSTORE (alias: $ALIAS)"
echo
echo "SHA-256 отпечаток (понадобится в RuStore, Firebase, VK ID для Android):"
"$KEYTOOL" -list -v -keystore "$KEYSTORE" -storepass "$PASSWORD" -alias "$ALIAS" | grep -E "SHA256|SHA1" || true
echo
echo "Дальше:"
echo "  1. Резервная копия: скопируйте $KEYSTORE на флешку и в облако (iCloud Drive/Яндекс Диск),"
echo "     пароль — в менеджер паролей. Без них обновить приложение в RuStore нельзя."
echo "  2. Сборка релиза: bash scripts/release.sh 1.0.0"
echo "  3. (Для GitHub Actions) Settings → Secrets → Actions:"
echo "     NASMENU_KEYSTORE_B64 = содержимое $KEYSTORE.b64 (pbcopy < $KEYSTORE.b64)"
echo "     NASMENU_KEYSTORE_PASSWORD и NASMENU_KEY_PASSWORD = пароль, NASMENU_KEY_ALIAS = $ALIAS"
