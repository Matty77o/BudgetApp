"""Adds a Content Security Policy to index.html when the web app is published.

Only the app's own script (matched by its hash) may run, and the page may only talk to GitHub's API
and the two code libraries it loads on demand (the receipt reader and the PDF reader). Anything else —
injected scripts, sending data to another site — is blocked by the browser.
"""
import base64, hashlib, re, sys

path = sys.argv[1] if len(sys.argv) > 1 else "index.html"
html = open(path, encoding="utf-8").read()
import time
html = html.replace("__APP_BUILD__", str(int(time.time() * 1000)))   # publish time: lets the app tell a bug was fixed
scripts = re.findall(r"<script>(.*?)</script>", html, flags=re.S)
if len(scripts) != 1:
    sys.exit(f"expected exactly one inline script, found {len(scripts)}")
digest = base64.b64encode(hashlib.sha256(scripts[0].encode("utf-8")).digest()).decode()
LIBS = "https://cdn.jsdelivr.net https://cdnjs.cloudflare.com"
csp = "; ".join([
    "default-src 'none'",
    f"script-src 'sha256-{digest}' {LIBS} 'wasm-unsafe-eval'",
    f"worker-src 'self' blob: {LIBS}",
    f"connect-src https://api.github.com {LIBS} https://tessdata.projectnaptha.com data: blob:",
    "img-src 'self' data: blob:",
    "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
    "font-src https://fonts.gstatic.com data:",
    "manifest-src 'self'",
    "base-uri 'none'",
    "form-action 'none'",
    "object-src 'none'",
])
meta = f'<meta http-equiv="Content-Security-Policy" content="{csp}">'
if "Content-Security-Policy" in html:
    sys.exit("index.html already has a CSP")
html = re.sub(r"<head>", "<head>\n" + meta, html, count=1)
open(path, "w", encoding="utf-8").write(html)
print("CSP added, script hash sha256-" + digest)
