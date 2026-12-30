"""Copy the unchanged web app into the APK and bundle its Google Fonts."""
import pathlib, re, shutil, urllib.request

root = pathlib.Path(__file__).resolve().parents[2]
main = root / "android/app/src/main"
www = main / "assets/www"
fonts = main / "assets/gfonts"
for d in (www, fonts, main / "res/drawable-nodpi", main / "res/mipmap-xxxhdpi"):
    d.mkdir(parents=True, exist_ok=True)

for name in ["index.html", "manifest.webmanifest", "sw.js", "icon-192.png",
             "icon-512.png", "icon-maskable-512.png", "apple-touch-icon.png"]:
    shutil.copy(root / name, www / name)
shutil.copy(root / "icon-maskable-512.png", main / "res/drawable-nodpi/web_icon.png")
shutil.copy(root / "icon-192.png", main / "res/mipmap-xxxhdpi/ic_launcher.png")

def get(url):
    ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36"
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": ua}), timeout=60) as r:
        return r.read()

html = (root / "index.html").read_text(encoding="utf-8")
css_url = re.search(r'href="(https://fonts\.googleapis\.com/css2[^"]+)"', html).group(1)
css = get(css_url.replace("&amp;", "&")).decode()
urls = sorted(set(re.findall(r"url\((https://fonts\.gstatic\.com/[^)]+\.woff2)\)", css)))
assert urls, "no font files found"
for url in urls:
    target = fonts / url.split("fonts.gstatic.com/", 1)[1]
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(get(url))
(fonts / "fonts.css").write_text(css, encoding="utf-8")
print(f"bundled {len(urls)} font files")
