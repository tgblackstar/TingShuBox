"""Refresh offline story metadata using the mobile site's public search form."""
import json
import time
from pathlib import Path
from urllib.parse import quote, urlsplit
from urllib.request import Request, urlopen

base = Path(__file__).parent
path = base / "src/main/assets/selection.json"
catalog = json.loads(path.read_text())
items = catalog["items"]
seen = {int(row["album_id"]) for row in items}
for row in json.loads((base / "stories_seed.json").read_text()):
    if row["album_id"] not in seen:
        items.append(row)
        seen.add(row["album_id"])


def save():
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(catalog, ensure_ascii=False, separators=(",", ":")))
    temp.replace(path)


save()
initial = len(items)
# Search by title. The generic query's later pages contain mostly unlisted albums.
terms = ("白眉大侠", "三国演义", "隋唐演义", "水浒传", "三侠五义", "封神演义", "西游记",
         "杨家将", "岳飞传", "雍正剑侠图", "说唐", "大明英烈", "童林传", "包公案", "七侠五义")
markers = ("评书", "评话", "讲古", "单田芳", "刘兰芳", "田连元", "袁阔成", "王玥波",
           "连丽如", "张少佐", "马长辉", "王子封臣", "田战义", "石连君", "韩占军")
last = None
for term in terms:
    if last is not None:
        time.sleep(max(0, 13 - (time.monotonic() - last)))
    last = time.monotonic()
    url = "https://m.i275.com/tingyou-app/search?keyword=" + quote(term) + "&page=1&client=h5"
    try:
        req = Request(url, headers={"Referer": "https://m.i275.com/", "Accept": "application/json",
                                    "User-Agent": "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"})
        with urlopen(req, timeout=10) as stream:
            result = json.loads(stream.read(2000000))
        if str(result.get("code", 200)) not in ("0", "200"):
            break
        before = len(items)
        for row in result["data"]["items"][:50]:
            album = int(row.get("album_id") or 0)
            if album <= 0 or album in seen or row.get("extracted") not in (True, "true"):
                continue
            text = " ".join(str(row.get(k) or "") for k in ("title", "teller", "author"))
            if not row.get("title") or not any(marker in text for marker in markers):
                continue
            pic = str(row.get("cover_url") or "")
            if urlsplit(pic).netloc not in ("file.tingyou8.vip", "bookpic.lrts.me"):
                pic = ""
            items.append(dict(album_id=album, extracted=True, count=int(row.get("count") or 0),
                              cover_url=("https://" + pic.split("//", 1)[-1]) if pic else "",
                              **{k: str(row.get(k) or "")[:300] for k in ("title", "teller", "author")}))
            seen.add(album)
        if len(items)>before:
            save()
        print("Story selection", term, "added", len(items)-before, flush=True)
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("Stopping catalog refresh", type(error).__name__, getattr(error, "code", ""))
        break
print("Additional story albums", len(items)-initial)
