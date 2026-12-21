#!/usr/bin/env bash
# ينشر أحدث نسخة من أي منتج على ريبو التحميل العام.
# الريبو العام فيه release واحد ثابت اسمه "latest"، وبيتبدّل جواه ملف المنتج بس.
# كل النسخ القديمة بتفضل في الريبو الخاص، والريبو العام بيشيل أحدث نسخة من كل منتج.
#
#   GH_TOKEN=... ./scripts/publish-downloads.sh android      [tag]
#   GH_TOKEN=... ./scripts/publish-downloads.sh desktop      [tag]
#   GH_TOKEN=... ./scripts/publish-downloads.sh mail-android [tag]
#   GH_TOKEN=... ./scripts/publish-downloads.sh mail-desktop [tag]
#
# من غير tag، بياخد أحدث release مطابق من الريبو الخاص.
set -euo pipefail

API="https://api.github.com"
UPLOADS="https://uploads.github.com"
: "${GH_TOKEN:?set GH_TOKEN to a token that can write both repos}"

kind="${1:?usage: publish-downloads.sh <android|desktop|mail-android|mail-desktop> [tag]}"
want_tag="${2:-}"

case "$kind" in
  android)      SRC="amrezo134/Chatapp";      PREFIX="Release_v";     DST_NEW="amrezo134/Rasl";      DST_OLD="amrezo134/chatapp-downloads" ;;
  desktop)      SRC="amrezo134/Chatapp";      PREFIX="Desktop_v";     DST_NEW="amrezo134/Rasl";      DST_OLD="amrezo134/chatapp-downloads" ;;
  mail-android) SRC="amrezo134/Creatix-Mail"; PREFIX="MailRelease_v"; DST_NEW="amrezo134/Rasl-mail"; DST_OLD="amrezo134/creatix-mail-downloads" ;;
  mail-desktop) SRC="amrezo134/Chatapp";      PREFIX="MailDesktop_v"; DST_NEW="amrezo134/Rasl-mail"; DST_OLD="amrezo134/creatix-mail-downloads" ;;
  *) echo "نوع غير معروف: $kind"; exit 2 ;;
esac

auth=(-H "Authorization: token $GH_TOKEN" -H "Accept: application/vnd.github+json")

# الريبو العام: بنجرّب الاسم الجديد الأول وبعدين القديم، فالاسكربت يشتغل قبل تغيير الاسم وبعده
pick_dst() {
  local code
  code="$(curl -sSL -o /dev/null -w '%{http_code}' "${auth[@]}" "$API/repos/$1")"
  [ "$code" = "200" ] && { echo "$1"; return 0; }
  return 1
}
if pick_dst "$DST_NEW" >/dev/null; then DST="$DST_NEW"; elif pick_dst "$DST_OLD" >/dev/null; then DST="$DST_OLD"; else
  echo "مفيش ريبو عام باسم $DST_NEW ولا $DST_OLD"; exit 1
fi
echo "== الريبو العام: $DST"

priv="$(curl -sSL "${auth[@]}" "$API/repos/$DST" | jq -r 'if has("private") then (.private|tostring) else "missing" end')"
[ "$priv" = "false" ] || { echo "الريبو العام $DST مش موجود أو مش عام ($priv)"; exit 1; }

# علامة تجارية حسب النوع، بتُستخدم في وصف الإصدار
case "$kind" in
  android|desktop) brand="رَسْل" ;;
  *) brand="بريد رَسْل" ;;
esac

echo "== أحدث نسخة من $SRC"
rels="$(curl -sSL "${auth[@]}" "$API/repos/$SRC/releases?per_page=100")"
if [ -n "$want_tag" ]; then tag="$want_tag"; else
  tag="$(echo "$rels" | jq -r --arg p "$PREFIX" '[.[] | select((.draft|not) and (.tag_name|startswith($p)))][0].tag_name // empty')"
fi
[ -n "$tag" ] || { echo "مفيش release بيبدأ بـ $PREFIX"; exit 1; }
rel="$(echo "$rels" | jq -c --arg t "$tag" '.[] | select(.tag_name==$t)')"
[ -n "$rel" ] || { echo "مش لاقي الـ release $tag"; exit 1; }
echo "   $tag"

work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT

# اختيار الملفات واسم كل ملف في الريبو العام
map_asset() {
  local n="$1"
  case "$kind" in
    android)      case "$n" in *.apk) echo "Chatapp.apk" ;; latest.json) echo "latest.json" ;; esac ;;
    desktop)      case "$n" in *Setup*.exe|*setup*.exe) echo "Chatapp-Desktop-Setup.exe" ;;
                               *Portable*.zip|*portable*.zip) echo "Chatapp-Desktop-Portable.zip" ;; esac ;;
    mail-android) case "$n" in *.apk) echo "CreatixMail.apk" ;; esac ;;
    mail-desktop) case "$n" in *Setup*.exe|*setup*.exe) echo "CreatixMail-Desktop-Setup.exe" ;;
                               *Portable*.zip|*portable*.zip) echo "CreatixMail-Desktop-Portable.zip" ;; esac ;;
  esac
}

# الاسم التجاري اللي الناس بتشوفه، جنب الاسم القديم اللي التحديث بيعتمد عليه.
# القديم ما بيتشالش ولا بيتغير، عشان أي نسخة مثبتة أو رابط قديم يفضل شغال.
alias_name() {
  case "$1" in
    Chatapp.apk) echo "Rasl.apk" ;;
    CreatixMail.apk) echo "Rasl-Mail.apk" ;;
    Chatapp-Desktop-Setup.exe) echo "Rasl-Setup.exe" ;;
    Chatapp-Desktop-Portable.zip) echo "Rasl-Portable.zip" ;;
    CreatixMail-Desktop-Setup.exe) echo "Rasl-Mail-Setup.exe" ;;
    CreatixMail-Desktop-Portable.zip) echo "Rasl-Mail-Portable.zip" ;;
    *) echo "" ;;
  esac
}

echo "== تنزيل الملفات"
: > "$work/pairs"
: > "$work/aliases"
while IFS=$'\t' read -r name url; do
  [ -n "$name" ] || continue
  pub="$(map_asset "$name")"
  [ -n "$pub" ] || { echo "   سايب: $name"; continue; }
  echo "   $name  ->  $pub"
  # بننزّل من API الـ asset (مش لينك github.com) عشان يشتغل والريبو خاص
  curl -sSL -H "Authorization: token $GH_TOKEN" -H "Accept: application/octet-stream" -o "$work/$pub" "$url"
  printf '%s\n' "$pub" >> "$work/pairs"
done < <(echo "$rel" | jq -r '.assets[] | "\(.name)\t\(.url)"')

[ -s "$work/pairs" ] || { echo "مفيش ملفات مناسبة في الـ release"; exit 1; }

# مانيفست للأندرويد: التطبيق بيقراه عشان يعرف فيه نسخة جديدة
if [ "$kind" = "mail-android" ]; then
  apkf="$(ls "$work" | grep -i '\.apk$' | head -1)"
  ver="${tag#MailRelease_v}"
  sz="$(stat -c%s "$work/$apkf")"
  sh="$(sha256sum "$work/$apkf" | cut -d' ' -f1)"
  nt="$(echo "$rel" | jq -r '.body // ""')"
  jq -nc --arg v "$ver" --argjson s "$sz" --arg h "$sh" --arg n "$nt" \
    '{versionName:$v,apkUrl:"",size:$s,sha256:$h,notes:($n|.[0:700])}' > "$work/latest.json"
  echo "latest.json" >> "$work/pairs"
fi

# حماية من تنزيل صفحة JSON بدل الملف
while read -r f; do
  case "$f" in
    *.apk) file "$work/$f" | grep -qi 'zip\|android\|apk' || { echo "الأبك بايظ: $f"; exit 1; } ;;
    *.json) jq -e . "$work/$f" >/dev/null || { echo "الملف بايظ: $f"; exit 1; } ;;
    *) [ "$(stat -c%s "$work/$f")" -gt 1000000 ] || { echo "الملف صغير أوي: $f"; exit 1; } ;;
  esac
done < "$work/pairs"

# الـ release الثابت في الريبو العام
rid="$(curl -sS "${auth[@]}" "$API/repos/$DST/releases/tags/latest" | jq -r '.id // empty')"
if [ -z "$rid" ]; then
  echo "== إنشاء release ثابت اسمه latest"
  newrel="$(jq -nc --arg b "أحدث نسخة من $brand." '{tag_name:"latest",name:"أحدث نسخة",body:$b,draft:false,prerelease:false}')"
  rid="$(curl -sS -X POST "${auth[@]}" -H "Content-Type: application/json" "$API/repos/$DST/releases" \
    -d "$newrel" | jq -r '.id // empty')"
  [ -n "$rid" ] || { echo "فشل إنشاء الـ release"; exit 1; }
fi

# الرابط المنشور في المانيفست بيتقري قبل أي تبديل، عشان ما يتغيّرش أبدًا بعد كده
# (لازم base يكون معرّف قبل السطر ده، وإلا القراية بترجع فاضي والرابط بيتغيّر من غير ما حد ياخد باله)
base="https://github.com/$DST/releases/download/latest"
prev_apk_url="$(curl -sSL "$base/latest.json" 2>/dev/null | jq -r '.apkUrl // empty' 2>/dev/null || true)""

echo "== تبديل الملفات في release latest"
existing="$(curl -sS "${auth[@]}" "$API/repos/$DST/releases/$rid/assets?per_page=100")"
while read -r f; do
  old="$(echo "$existing" | jq -r --arg n "$f" '.[] | select(.name==$n) | .id')"
  if [ -n "$old" ]; then
    curl -sS -o /dev/null -w "   حذف القديم $f: %{http_code}\n" -X DELETE "${auth[@]}" "$API/repos/$DST/releases/assets/$old"
  fi
  case "$f" in
    *.apk) ct="application/vnd.android.package-archive" ;;
    *.json) ct="application/json" ;;
    *) ct="application/octet-stream" ;;
  esac
  curl -sS -X POST "${auth[@]}" -H "Content-Type: $ct" --data-binary "@$work/$f" \
    "$UPLOADS/repos/$DST/releases/$rid/assets?name=$f" | jq -c '{name,size,state}'
  # نسخة بالاسم التجاري، نفس البايتات بالظبط، والاسم القديم بيفضل مكانه
  alias="$(alias_name "$f")"
  if [ -n "$alias" ]; then
    old_alias="$(echo "$existing" | jq -r --arg n "$alias" '.[] | select(.name==$n) | .id')"
    [ -n "$old_alias" ] && curl -sS -o /dev/null -X DELETE "${auth[@]}" "$API/repos/$DST/releases/assets/$old_alias"
    curl -sS -X POST "${auth[@]}" -H "Content-Type: $ct" --data-binary "@$work/$f" \
      "$UPLOADS/repos/$DST/releases/$rid/assets?name=$alias" | jq -c '{name,size,state}'
    printf '%s\n' "$alias" >> "$work/aliases"
  fi
done < "$work/pairs"

# المانيفستات: latest.json للأندرويد بيشاور على ملف الأبك الثابت
base="https://github.com/$DST/releases/download/latest"
if [ -f "$work/latest.json" ]; then
  echo "== تصحيح apkUrl (بيفضل على الاسم القديم عن قصد: تحديث الموبايل بيعتمد عليه)"
  apk_pub="Chatapp.apk"; [ "$kind" = "mail-android" ] && apk_pub="CreatixMail.apk"
  # الرابط اللي في المانيفست المنشور ما بيتغيرش أبدًا: بناخد القيمة الموجودة بالفعل زي ما هي.
  # النسخة الجديدة بتوصل لأن الملف اللي الرابط بيشاور عليه هو اللي بيتبدّل، مش الرابط نفسه.
  # القيمة الافتراضية بتتحسب بس لو مفيش مانيفست منشور قبل كده.
  apk_url="${prev_apk_url:-}"; [ -n "$apk_url" ] || apk_url="$base/$apk_pub"
  echo "   apkUrl: $apk_url"
  jq --arg u "$apk_url" '.apkUrl = $u' "$work/latest.json" > "$work/latest.tmp"
  old="$(curl -sS "${auth[@]}" "$API/repos/$DST/releases/$rid/assets?per_page=100" | jq -r '.[] | select(.name=="latest.json") | .id')"
  [ -n "$old" ] && curl -sS -o /dev/null -X DELETE "${auth[@]}" "$API/repos/$DST/releases/assets/$old"
  curl -sS -X POST "${auth[@]}" -H "Content-Type: application/json" --data-binary "@$work/latest.tmp" \
    "$UPLOADS/repos/$DST/releases/$rid/assets?name=latest.json" | jq -c '{name,size,state}'
fi

if [ "$kind" = "desktop" ] || [ "$kind" = "mail-desktop" ]; then
  mf="desktop.json"; [ "$kind" = "mail-desktop" ] && mf="mail-desktop.json"
  echo "== كتابة $mf"
  jq -nc --arg t "$tag" --arg n "$(echo "$rel" | jq -r '.name // .tag_name')" \
     --arg b "$(echo "$rel" | jq -r '.body // ""')" --arg p "$(echo "$rel" | jq -r '.published_at // ""')" \
     --arg u "https://github.com/$DST/releases/tag/latest" \
     '{version:($t|sub("^[A-Za-z]+_v";"")),tag:$t,name:$n,notes:($b|.[0:700]),publishedAt:$p,url:$u}' > "$work/$mf"
  old="$(curl -sS "${auth[@]}" "$API/repos/$DST/releases/$rid/assets?per_page=100" | jq -r --arg n "$mf" '.[] | select(.name==$n) | .id')"
  [ -n "$old" ] && curl -sS -o /dev/null -X DELETE "${auth[@]}" "$API/repos/$DST/releases/assets/$old"
  curl -sS -X POST "${auth[@]}" -H "Content-Type: application/json" --data-binary "@$work/$mf" \
    "$UPLOADS/repos/$DST/releases/$rid/assets?name=$mf" | jq -c '{name,size,state}'
fi

# تحديث وصف الـ release بآخر الأرقام
echo "== تحديث الوصف"
body="أحدث نسخة من $brand. الملفات بتتبدّل هنا أول ما تنزل نسخة جديدة."
fetch_manifest() {
  local name="$1" field="$2"
  local aid
  aid="$(curl -sS "${auth[@]}" "$API/repos/$DST/releases/$rid/assets?per_page=100" | jq -r --arg n "$name" '.[] | select(.name==$n) | .id')"
  [ -n "$aid" ] || return 0
  curl -sSL -H "Authorization: token $GH_TOKEN" -H "Accept: application/octet-stream" "$API/repos/$DST/releases/assets/$aid" \
    | jq -r --arg f "$field" '.[$f] // empty' 2>/dev/null || true
}
av="$(fetch_manifest latest.json versionName)"
dv="$(fetch_manifest desktop.json version)"
mv="$(fetch_manifest mail-desktop.json version)"
[ -n "$av" ] && body="$body"$'\n\n'"- أندرويد: $av"
[ -n "$dv" ] && body="$body"$'\n'"- ويندوز: $dv"
[ -n "$mv" ] && body="$body"$'\n'"- ويندوز بريد رَسْل: $mv"

# روابط مباشرة لكل الأسماء التجارية الموجودة في الإصدار (مش بس اللي اترفعت في التشغيلة دي)
branded="Rasl.apk Rasl-Setup.exe Rasl-Portable.zip Rasl-Mail.apk Rasl-Mail-Setup.exe Rasl-Mail-Portable.zip"
present="$(curl -sS "${auth[@]}" "$API/repos/$DST/releases/$rid/assets?per_page=100" | jq -r '.[].name')"
links=""
for a in $branded; do
  echo "$present" | grep -qx "$a" || continue
  links="${links:+$links · }[$a]($base/$a)"
done
[ -n "$links" ] && body="$body"$'\n\n'"- تحميل: $links"
curl -sS -o /dev/null -w "   body: %{http_code}\n" -X PATCH "${auth[@]}" -H "Content-Type: application/json" \
  "$API/repos/$DST/releases/$rid" -d "$(jq -nc --arg b "$body" '{body:$b}')"

echo
echo "تم: https://github.com/$DST/releases/latest"
