#!/usr/bin/env bash
# ينشر نسخة واحدة بس على ريبو التحميل العام: الأبك + latest.json، ويشيل أي نسخة قديمة.
# مفيش كود ولا مفاتيح بتوصل للريبو العام — الأبك و latest.json بس.
#
# الاستخدام:
#   GH_TOKEN=... ./scripts/publish-latest-apk.sh Release_v2.77
#
# الشرط: الـ Release في الريبو الخاص يكون فيه الأبك و latest.json.
set -euo pipefail

PRIVATE_REPO="amrezo134/Chatapp"
PUBLIC_REPO="amrezo134/chatapp-downloads"
TAG="${1:?usage: publish-latest-apk.sh <tag, e.g. Release_v2.77>}"
: "${GH_TOKEN:?set GH_TOKEN to a token that can write both repos}"

API="https://api.github.com"
UPLOADS="https://uploads.github.com"
auth=(-H "Authorization: token $GH_TOKEN" -H "Accept: application/vnd.github+json")

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

echo "== قراءة الـ release $TAG من $PRIVATE_REPO"
rel="$(curl -sS "${auth[@]}" "$API/repos/$PRIVATE_REPO/releases/tags/$TAG")"
echo "$rel" | jq -e '.id' >/dev/null || { echo "مفيش release بالاسم ده"; exit 1; }

apk_name="$(echo "$rel" | jq -r '[.assets[] | select(.name|ascii_downcase|endswith(".apk"))][0].name // empty')"
apk_url="$(echo "$rel" | jq -r '[.assets[] | select(.name|ascii_downcase|endswith(".apk"))][0].browser_download_url // empty')"
json_url="$(echo "$rel" | jq -r '[.assets[] | select(.name=="latest.json")][0].browser_download_url // empty')"
[ -n "$apk_name" ] || { echo "الـ release مفيهوش أبك"; exit 1; }
[ -n "$json_url" ] || { echo "الـ release مفيهوش latest.json"; exit 1; }

echo "== تنزيل $apk_name"
curl -sSL -H "Authorization: token $GH_TOKEN" -o "$work/$apk_name" "$apk_url"
curl -sSL -H "Authorization: token $GH_TOKEN" -o "$work/latest.json" "$json_url"
# حماية: لو التنزيل رجّع صفحة JSON بدل الملف، نوقف
file "$work/$apk_name" | grep -qi 'zip\|android\|apk' || { echo "الملف اللي اتنزّل مش أبك:"; file "$work/$apk_name"; exit 1; }
jq -e '.versionCode' "$work/latest.json" >/dev/null || { echo "latest.json بايظ"; exit 1; }

echo "== تصحيح رابط الأبك في latest.json"
jq --arg u "https://github.com/$PUBLIC_REPO/releases/download/$TAG/$apk_name" '.apkUrl = $u' \
  "$work/latest.json" > "$work/latest.public.json"

echo "== مسح النسخ القديمة من $PUBLIC_REPO"
for id in $(curl -sS "${auth[@]}" "$API/repos/$PUBLIC_REPO/releases?per_page=100" | jq -r '.[].id'); do
  curl -sS -o /dev/null -w "deleted release $id: %{http_code}\n" -X DELETE "${auth[@]}" "$API/repos/$PUBLIC_REPO/releases/$id"
done
for t in $(curl -sS "${auth[@]}" "$API/repos/$PUBLIC_REPO/git/refs/tags" | jq -r '.[].ref' | sed 's#refs/tags/##'); do
  curl -sS -o /dev/null -w "deleted tag $t: %{http_code}\n" -X DELETE "${auth[@]}" "$API/repos/$PUBLIC_REPO/git/refs/tags/$t"
done

echo "== إنشاء release $TAG على $PUBLIC_REPO"
new="$(curl -sS -X POST "${auth[@]}" -H "Content-Type: application/json" \
  "$API/repos/$PUBLIC_REPO/releases" \
  -d "$(jq -nc --arg t "$TAG" --arg n "Chatapp ${TAG#Release_v}" \
        '{tag_name:$t,name:$n,body:"أحدث نسخة من تطبيق Chatapp — النسخ القديمة بتتشال أول ما تنزل نسخة جديدة.",draft:false,prerelease:false}')")"
rid="$(echo "$new" | jq -r '.id // empty')"
[ -n "$rid" ] || { echo "فشل إنشاء الـ release:"; echo "$new" | head -20; exit 1; }

echo "== رفع الأبك"
curl -sS -X POST "${auth[@]}" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary "@$work/$apk_name" "$UPLOADS/repos/$PUBLIC_REPO/releases/$rid/assets?name=$apk_name" \
  | jq -c '{name,size,state}'

echo "== رفع latest.json"
curl -sS -X POST "${auth[@]}" -H "Content-Type: application/json" \
  --data-binary "@$work/latest.public.json" "$UPLOADS/repos/$PUBLIC_REPO/releases/$rid/assets?name=latest.json" \
  | jq -c '{name,size,state}'

echo
echo "تم. لينك التحميل: https://github.com/$PUBLIC_REPO/releases/latest"
echo "الفحص: curl -sSL https://github.com/$PUBLIC_REPO/releases/latest/download/latest.json | jq .apkUrl"
