"""Supplement, never replace, the offline catalog with public album metadata."""
import json
import time
from pathlib import Path
from urllib.parse import quote, urlsplit
from urllib.request import Request, urlopen

path = Path(__file__).parent / "src/main/assets/selection.json"
catalog = json.loads(path.read_text())
items = catalog["items"]
seen = {int(row["album_id"]) for row in items}
initial = len(items)
# Use a few different narrators. Keep the first live queries available for fresh pages.
for i, term in enumerate(("袁阔成", "张少佐", "王玥波", "连丽如", "田战义", "石连君", "刘兰芳", "田连元")):
    if i:
        time.sleep(3)
    url = "https://m.i275.com/tingyou-app/search?keyword=" + quote(term) + "&page=1&client=h5"
    try:
        req = Request(url, headers={"Referer": "https://m.i275.com/", "Accept": "application/json",
                                    "User-Agent": "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"})
        with urlopen(req, timeout=9) as stream:
            result = json.loads(stream.read(2000000))
        if str(result.get("code", 200)) not in ("0", "200"):
            print("Catalog unavailable", result.get("code"))
            break
        before = len(items)
        for row in result["data"]["items"][:30]:
            album = int(row.get("album_id") or 0)
            if album <= 0 or album in seen or row.get("extracted") not in (True, "true"):
                continue
            text = " ".join(str(row.get(k) or "") for k in ("title", "teller", "author"))
            if not row.get("title") or term not in text:
                continue
            pic = str(row.get("cover_url") or "")
            if urlsplit(pic).netloc not in ("file.tingyou8.vip", "bookpic.lrts.me"):
                continue
            items.append(dict(album_id=album, extracted=True, count=int(row.get("count") or 0),
                              cover_url="https://" + pic.split("//",1)[-1],
                              **{k:str(row.get(k) or "")[:300] for k in ("title","teller","author")}))
            seen.add(album)
        print("Story selection", term, len(items)-before)
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("Stopping catalog refresh",type(error).__name__,getattr(error,"code",""))
        break
if len(items)>initial:
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(catalog,ensure_ascii=False,separators=(",",":")))
    temp.replace(path)
print("Additional story albums", len(items)-initial)
