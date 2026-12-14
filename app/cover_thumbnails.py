"""Generate a small offline first screen from the app's bundled public book lists."""
import hashlib
import io
import json
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

from PIL import Image

root = Path(__file__).parent / "src/main"
output = root / "assets/covers"
output.mkdir(exist_ok=True)
Image.MAX_IMAGE_PIXELS = 12_000_000


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def thumbnail(url):
    parts = urlsplit(url)
    if parts.scheme != "https" or parts.netloc not in {"file.tingyou8.vip", "bookpic.lrts.me"}:
        return False
    try:
        request = Request(url, headers={"User-Agent": "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"})
        with build_opener(NoRedirect).open(request, timeout=5) as response:
            data = response.read(5 * 1024 * 1024 + 1)
        if len(data) > 5 * 1024 * 1024:
            return False
        with Image.open(io.BytesIO(data), formats=["JPEG", "PNG", "GIF", "WEBP"]) as image:
            image.thumbnail((320, 320))
            result = io.BytesIO()
            image.convert("RGB").save(result, "WEBP", quality=80)
        key = hashlib.sha256(url.encode()).hexdigest().lstrip("0") or "0"
        (output / (key + ".webp")).write_bytes(result.getvalue())
        return True
    except (OSError, ValueError, Image.DecompressionBombError) as error:
        print(parts.netloc, type(error).__name__, getattr(error, "code", ""))
        return False


rows = []
for name in ("picks", "popular"):
    rows.extend(json.loads((root / f"res/raw/{name}.json").read_text())["data"]["items"])
selection = json.loads((root / "assets/selection.json").read_text())["items"]
rows.extend(selection[:16])
rows.extend([book for book in selection if "评书" in book["title"]][:10])
urls = list(dict.fromkeys(row["cover_url"] for row in rows if row.get("cover_url")))
with ThreadPoolExecutor(max_workers=4) as pool:
    print("Prepared", sum(pool.map(thumbnail, urls)), "of", len(urls), "thumbnails")
