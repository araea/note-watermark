#!/usr/bin/env bash
# Publish a released, verified APK + latest.json + landing page + brand icon to the
# domestic Aliyun mirror (ssh bot). GitHub release must already exist with the same APK digest.
#
#   sh deploy/publish-aliyun.sh [apk] [--skip-github-check]
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
cd "$ROOT"

HOST="${NOTE_WATERMARK_SSH_HOST:-bot}"
BASE="https://120.26.241.127/note-watermark"
DIR=/var/www/note-watermark
ROUTE=/etc/caddy/routes/45-note-watermark.caddy
PKG=com.jy.notewatermark
REPO=araea/note-watermark
CERT=ef6c55d6aef5b629b46deb52d85dbbbbaf0aa4c1336deeb5c448e8f7a7610ac0
APK=build/NoteWatermark.apk
GH=${GH:-gh}

for arg in "$@"; do
  case "$arg" in
    --skip-github-check) skip_github=1 ;;
    *) APK="$arg" ;;
  esac
done
skip_github=${skip_github:-0}

CODE=$(sed -n "s/.*versionCode \([0-9][0-9]*\).*/\1/p" build.gradle)
VERSION=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" build.gradle)
TAG="$CODE-$VERSION"
NOTES="$ROOT/README.md"
ASSET="NoteWatermark-$VERSION.apk"
[ -n "$CODE" ] && [ -n "$VERSION" ] || { echo "cannot read version from build.gradle" >&2; exit 1; }
[ -f "$APK" ] || { echo "missing $APK - run ./build.sh first" >&2; exit 1; }
[ -f "$NOTES" ] || { echo "missing $NOTES" >&2; exit 1; }

apksigner verify --print-certs "$APK" | grep -F "certificate SHA-256 digest: $CERT" >/dev/null || {
  echo "APK is not signed by the 素笺 identity" >&2; exit 1; }
aapt2 dump badging "$APK" | grep -F "package: name='$PKG' versionCode='$CODE' versionName='$VERSION'" >/dev/null || {
  echo "APK package/version does not match build.gradle" >&2; exit 1; }
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(stat -c%s "$APK")
FALLBACK="https://github.com/$REPO/releases/download/$TAG/NoteWatermark.apk"
PAGE="$BASE/"
PUBLISHED=$(date -u +%Y-%m-%dT%H:%M:%SZ)

if [ "$skip_github" = 0 ]; then
  timeout -k 10 90 "$GH" release view "$TAG" --repo "$REPO" --json isDraft,isPrerelease,assets |
    python3 -c '
import json,sys
d=json.load(sys.stdin); name=sys.argv[1]; sha=sys.argv[2]
assert d["isDraft"] is False and d["isPrerelease"] is False, "GitHub release is not published"
assert any(a["name"]==name and a.get("digest")=="sha256:"+sha for a in d["assets"]), "GitHub asset digest differs"
' NoteWatermark.apk "$SHA"
fi

mkdir -p build/aliyun
STAGE=build/aliyun
rm -rf "$STAGE" && mkdir -p "$STAGE"

python3 - "$VERSION" "$CODE" "$TAG" "$SIZE" "$SHA" "$ASSET" "$FALLBACK" "$PAGE" "$PUBLISHED" "$NOTES" "$STAGE" <<'PY'
import base64, html, json, pathlib, re, sys
version, code, tag, size, sha, asset, fallback, page, published, notes_path, stage = sys.argv[1:12]
wordmark_b64 = base64.b64encode(pathlib.Path('res/font/sujian_wordmark.ttf').read_bytes()).decode('ascii')
size = int(size); code = int(code)
md = pathlib.Path(notes_path).read_text(encoding='utf-8')
manifest = {
    "package": "com.jy.notewatermark",
    "tag": tag,
    "versionName": version,
    "versionCode": code,
    "size": size,
    "sha256": sha,
    "apk": asset,
    "url": page + asset,
    "fallbackUrl": fallback,
    "page": page,
    "publishedAt": published,
    "notes": md,
}
pathlib.Path(stage, 'latest.json').write_text(
    json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding='utf-8')

def esc(s): return html.escape(s)

def inline(s):
    s = esc(s)
    s = re.sub(r'\*\*(.+?)\*\*', r'<strong>\1</strong>', s)
    s = re.sub(r'`([^`]+)`', r'<code>\1</code>', s)
    return s

def md_to_html(text):
    out, para, in_list = [], [], False
    def flush_para():
        if para:
            out.append('<p>' + inline(' '.join(para)) + '</p>')
            para.clear()
    for raw in text.splitlines():
        line = raw.strip()
        is_item = line.startswith('- ') or line.startswith('* ')
        if (not line or is_item or line.startswith('#')) :
            flush_para()
        if in_list and not is_item:
            out.append('</ul>')
            in_list = False
        if not line:
            continue
        if is_item:
            if not in_list:
                out.append('<ul>')
                in_list = True
            out.append('<li>' + inline(line[2:].strip()) + '</li>')
        elif line.startswith('#'):
            level = len(line) - len(line.lstrip('#'))
            level = min(max(level, 1), 6)
            out.append(f'<h{level}>' + inline(re.sub(r'^#+\s*', '', line)) + f'</h{level}>')
        else:
            para.append(line)
    flush_para()
    if in_list:
        out.append('</ul>')
    return '\n'.join(out)

kb = size / 1024.0
human = f'{kb/1024:.2f} MB' if kb >= 1024 else f'{kb:.0f} KB'
date = published[:10]
# The card already carries the version heading; drop the note's own first heading.
md_body = re.sub(r'^\s*#+[^\n]*\n+', '', md, count=1) if md.lstrip().startswith('#') else md
body = md_to_html(md_body)
pathlib.Path(stage, 'icon.svg').write_text(
    pathlib.Path('artwork/icon.svg').read_text(encoding='utf-8'), encoding='utf-8')
page_html = f'''<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light dark">
<meta name="theme-color" content="#F3EADB" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#16120B" media="(prefers-color-scheme: dark)">
<meta property="og:title" content="素笺 {esc(version)} · 国内下载">
<meta property="og:description" content="ColorOS 便签与笔记的去水印、自定义水印与导出。">
<meta name="description" content="素笺：ColorOS 便签与笔记的去水印、自定义水印与导出；离线笔记库索引、可展开的笔记库选择。">
<link rel="icon" href="icon.svg" type="image/svg+xml">
<link rel="preload" href="icon.svg" as="image" type="image/svg+xml">
<title>素笺 {esc(version)} · 国内下载</title>
<style>
@font-face{{font-family:"Sujian Wordmark";src:url(data:font/ttf;base64,{wordmark_b64}) format("truetype");font-display:swap}}
:root{{--bg:#F3EADB;--card:#FFFBF4;--paper:#EFE4D1;--ink:#211B12;--muted:#5A5041;--line:#D9CDBB;--primary:#74570A;--on:#FFFFFF;--pc:#FFE4A8;--opc:#2A1C00;--hero-well:#FFF3D2;--hero-muted:#5A4510;--jade:#3E6B53;--jade-soft:#C5ECD0}}
@media (prefers-color-scheme:dark){{:root{{--bg:#16120B;--card:#30291F;--paper:#241F17;--ink:#F0E6D7;--muted:#CCC0AD;--line:#4F4639;--primary:#EBC46F;--on:#3F2C00;--pc:#5B4300;--opc:#FFE1A0;--hero-well:#4A3600;--hero-muted:#E3C98A;--jade:#AAD0B3;--jade-soft:#2A4E38}}}}
*{{box-sizing:border-box}}html{{-webkit-text-size-adjust:100%}}body{{margin:0;background:var(--bg);color:var(--ink);font:15px/1.65 system-ui,-apple-system,"Noto Sans SC","PingFang SC",sans-serif}}
main{{max-width:680px;margin:0 auto;padding:24px 16px 40px}}
header{{display:flex;align-items:center;gap:14px;margin:0 4px 18px}}
.logo{{width:60px;height:60px;border-radius:17px;flex:none;display:block;box-shadow:0 2px 6px rgba(80,55,10,.18)}}
h1{{font:400 35px/1.1 "Sujian Wordmark","Noto Serif CJK SC","Noto Serif SC","Songti SC",serif;margin:0;letter-spacing:.04em}}
header p{{margin:4px 0 0;color:var(--muted);font-size:13px}}
.card{{background:var(--card);border:1px solid var(--line);border-radius:24px;padding:18px;margin-top:14px}}
.hero{{background:var(--pc);color:var(--opc);border:0;padding:20px}}
.hero-top{{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:4px}}
.hero h2{{font-size:21px;line-height:1.25;margin:0}}
.tag{{font-size:11px;font-weight:700;padding:4px 10px;border-radius:999px;background:var(--hero-well);color:var(--hero-muted);white-space:nowrap}}
.hero>p{{margin:0;color:var(--hero-muted);font-size:13px}}
.btn{{display:flex;align-items:center;justify-content:center;gap:8px;width:100%;min-height:48px;margin-top:16px;border-radius:999px;background:var(--primary);color:var(--on);text-decoration:none;font-weight:700;font-size:15px}}
.btn:hover{{filter:brightness(1.06)}}.btn:active{{transform:translateY(1px)}}
.meta{{display:flex;flex-wrap:wrap;gap:6px 16px;margin-top:12px;color:var(--hero-muted);font-size:12px}}
.sha{{margin-top:10px;padding:9px 12px;border-radius:12px;background:var(--hero-well);color:var(--hero-muted);font:11px/1.5 ui-monospace,SFMono-Regular,Menlo,monospace;word-break:break-all}}
.notes h2{{font-size:18px;margin:0 0 6px}}
.notes h3{{font-size:14px;margin:18px 0 6px;color:var(--primary)}}
.notes h4{{font-size:13px;margin:14px 0 4px}}
.notes p,.notes ul{{margin:8px 0;color:var(--muted);font-size:14px}}.notes li{{margin:4px 0}}
.notes code{{background:var(--paper);padding:1px 5px;border-radius:5px;font-size:12px}}
.links{{display:flex;flex-wrap:wrap;gap:8px 10px;margin-top:16px;font-size:13px}}
.links a{{color:var(--primary);text-decoration:none;padding:6px 12px;border:1px solid var(--line);border-radius:999px;background:var(--card)}}
.links a:hover{{border-color:var(--primary)}}
footer{{margin-top:22px;color:var(--muted);font-size:12px;text-align:center}}
@media (prefers-reduced-motion:reduce){{*{{transition:none!important}}}}
</style>
</head>
<body><main>
<header><img class="logo" src="icon.svg" width="60" height="60" alt="素笺"><div><h1>素笺</h1><p>ColorOS 便签与笔记 · 去水印、自定义水印与离线导出</p></div></header>
<section class="card hero"><div class="hero-top"><h2>素笺 {esc(version)}</h2><span class="tag">国内镜像</span></div><p>国内直连下载 · 已签名 · 与 GitHub 发布逐字节一致</p>
<a class="btn" href="{esc(asset)}">下载 NoteWatermark {esc(version)}</a>
<div class="meta"><span>{human}</span><span>{esc(date)} 发布</span><span>版本号 {code}</span></div>
<div class="sha">SHA-256 · {esc(sha)}</div></section>
<section class="card notes"><h2>{esc(version)} 更新内容</h2>
{body}
</section>
<div class="links"><a href="https://modules.lsposed.org/module/com.jy.notewatermark/">LSPosed 模块市场</a><a href="https://github.com/araea/note-watermark">GitHub 源码</a><a href="latest.json">latest.json</a></div>
<footer>素笺只为检查和下载更新联网，不上传任何内容。</footer>
</main></body></html>
'''
pathlib.Path(stage, 'index.html').write_text(page_html, encoding='utf-8')
PY

# 1. Caddy route: atomic install, validate and reload, rollback on failure.
ssh "$HOST" 'set -eu
route='"$ROUTE"'
tmp=$(mktemp /etc/caddy/routes/.note-watermark.XXXXXXXX)
old="$tmp.old"
trap '\''rm -f "$tmp" "$old"'\'' EXIT
cat > "$tmp"
if test -f "$route" && cmp -s "$route" "$tmp"; then exit 0; fi
if test -f "$route"; then cp -p "$route" "$old"; fi
mv "$tmp" "$route"
chown root:caddy "$route" 2>/dev/null || chown root "$route"
chmod 640 "$route"
if ! caddy validate --envfile /etc/caddy/edge.env --config /etc/caddy/Caddyfile >/dev/null 2>&1 ||
   ! systemctl reload caddy; then
    if test -f "$old"; then cp -p "$old" "$route"; else rm -f "$route"; fi
    caddy validate --envfile /etc/caddy/edge.env --config /etc/caddy/Caddyfile >/dev/null 2>&1 && systemctl reload caddy || true
    echo "route validation failed; rolled back" >&2
    exit 1
fi
rm -f "$old"' < deploy/45-note-watermark.caddy

ssh "$HOST" "install -d -m 0755 $DIR"

# 2. Versioned APK: stream to a temp name, verify on the server, then rename atomically.
ssh "$HOST" "set -eu
cd $DIR
tmp=\$(mktemp .apk.XXXXXXXX)
trap 'rm -f \"\$tmp\"' EXIT
cat >\"\$tmp\"
chmod 644 \"\$tmp\"
if test -f '$ASSET' && cmp '$ASSET' \"\$tmp\"; then exit 0; fi
mv \"\$tmp\" '$ASSET'" <"$APK"
remote_sha=$(ssh "$HOST" "sha256sum '$DIR/$ASSET'" | cut -d' ' -f1)
[ "$remote_sha" = "$SHA" ] || { echo "remote APK digest mismatch: $remote_sha != $SHA" >&2; exit 1; }

put_remote() {
  ssh "$HOST" "set -eu
f='$DIR/$1'
tmp=\$(mktemp '$DIR/.site.XXXXXXXX')
trap 'rm -f \"\$tmp\"' EXIT
cat >\"\$tmp\"
chmod 644 \"\$tmp\"
mv \"\$tmp\" \"\$f\"" <"$2"
}
put_remote icon.svg "$STAGE/icon.svg"
put_remote index.html "$STAGE/index.html"

# 3. Manifest last: lock + monotonic versionCode, so readers never see a partial APK.
ssh "$HOST" "set -eu
cd $DIR
exec 9>.publish.lock
flock -x 9
tmp=\$(mktemp .manifest.XXXXXXXX)
trap 'rm -f \"\$tmp\"' EXIT
cat >\"\$tmp\"
python3 -c 'import json,os,sys; p=\"latest.json\"; n=int(sys.argv[1]); ok=(not os.path.exists(p)) or json.load(open(p))[\"versionCode\"] <= n; assert ok, \"refusing to roll back version\"' $CODE
chmod 644 \"\$tmp\"
mv \"\$tmp\" latest.json" <"$STAGE/latest.json"

# 4. HTTPS read-back: bytes and cache headers.
curl -fsS --retry 2 --max-time 30 "$BASE/latest.json" | cmp - "$STAGE/latest.json"
curl -fsS --retry 2 --max-time 30 "$BASE/" | cmp - "$STAGE/index.html"
curl -fsS --retry 2 --max-time 30 "$BASE/icon.svg" | cmp - "$STAGE/icon.svg"
curl -fsS --retry 2 --max-time 90 "$BASE/$ASSET" | cmp - "$APK"
apk_headers=$(curl -fsSI --max-time 30 "$BASE/$ASSET" | tr -d '\r')
echo "$apk_headers" | grep -qi '^cache-control: public, max-age=31536000, immutable'
echo "$apk_headers" | grep -qi '^content-type: application/vnd.android.package-archive'
curl -fsSI --max-time 30 "$BASE/latest.json" | tr -d '\r' | grep -qi '^cache-control: no-cache'
echo "Published 素笺 $VERSION ($CODE) to $BASE/"
echo "APK  $BASE/$ASSET  $SIZE bytes  sha256 $SHA"
