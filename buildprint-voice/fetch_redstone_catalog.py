import concurrent.futures as cf
import json
from pathlib import Path
from urllib.request import urlopen
REV="c89c506f24e5476d822166fa6f87cef1f52bb6ff"
REPO="Rektoooooo/computational-redstone"
root=Path("redstone-complete-upstream")
root.mkdir(exist_ok=True)
with urlopen(f"https://api.github.com/repos/{REPO}/git/trees/{REV}?recursive=1",timeout=30) as response:
    paths=[x["path"] for x in json.load(response)["tree"] if x["path"].startswith("worlds/primitives/") and x["path"].endswith((".litematic",".manifest.json"))]
def fetch(path):
    target=root/Path(path).relative_to("worlds/primitives")
    target.parent.mkdir(parents=True,exist_ok=True)
    if not target.exists():
        with urlopen(f"https://raw.githubusercontent.com/{REPO}/{REV}/{path}",timeout=45) as response:
            data=response.read()
        target.write_bytes(data)
    return target
with cf.ThreadPoolExecutor(max_workers=12) as pool:
    fetched=list(pool.map(fetch,paths))
print(len(fetched), "files",sum(x.suffix==".litematic" for x in fetched),"schematics")
