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
# The original snapshot already includes the first 评书 and 单田芳 results.
queries = [("评书", 2), ("单田芳", 2), ("王玥波", 1), ("评书", 3),
           ("刘兰芳", 1), ("田连元", 1), ("评书", 4), ("单田芳", 3),
           ("评话", 1), ("评书", 5), ("评书", 6), ("单田芳", 4)]
exhausted = set()
last = None
for term, page in queries:
    if term in exhausted:
        continue
    if last is not None:
        time.sleep(max(0, 13 - (time.monotonic() - last)))
    last = time.monotonic()
    url = "https://m.i275.com/tingyou-app/search?keyword=" + quote(term) + f"&page={page}&client=h5"
    try:
        req = Request(url, headers={"Referer": "https://m.i275.com/", "Accept": "application/json",
                                    "User-Agent": "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"})
        with urlopen(req, timeout=9) as stream:
            result = json.loads(stream.read(2000000))
        if str(result.get("code", 200)) not in ("0", "200"):
            print("Catalog unavailable", result.get("code"))
            break
        before = len(items)
        data = result["data"]
        if not data.get("has_more"):
            exhausted.add(term)
        for row in data["items"][:50]:
            album = int(row.get("album_id") or 0)
            if album <= 0 or album in seen or row.get("extracted") not in (True, "true"):
                continue
            text = " ".join(str(row.get(k) or "") for k in ("title", "teller", "author"))
            if not row.get("title") or not any(marker in text for marker in (term,"评书","评话","讲古")):
                continue
            pic = str(row.get("cover_url") or "")
            if urlsplit(pic).netloc not in ("file.tingyou8.vip", "bookpic.lrts.me"):
                continue
            items.append(dict(album_id=album, extracted=True, count=int(row.get("count") or 0),
                              cover_url="https://" + pic.split("//",1)[-1],
                              **{k:str(row.get(k) or "")[:300] for k in ("title","teller","author")}))
            seen.add(album)
        print("Story selection", term, page, len(data["items"]), "added", len(items)-before, "more", data.get("has_more"))
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("Stopping catalog refresh",type(error).__name__,getattr(error,"code",""))
        break
if len(items)>initial:
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(catalog,ensure_ascii=False,separators=(",",":")))
    temp.replace(path)
print("Additional story albums", len(items)-initial)
