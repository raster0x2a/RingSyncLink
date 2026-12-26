"""Check release metadata, Android resources and public source boundaries offline."""
from pathlib import Path
import hashlib
import re
import subprocess
from xml.etree import ElementTree as ET

root = Path(__file__).resolve().parents[1]
source = root / "app/src/main"
res = source / "res"
android = "{http://schemas.android.com/apk/res/android}"

def require(ok, reason):
    if not ok:
        raise SystemExit(reason)

def resources(folder):
    entries = {}
    for file in (res/folder).glob("*.xml"):
        for item in ET.parse(file).getroot():
            key = item.tag, item.attrib["name"]
            require(key not in entries, f"duplicate {key}")
            entries[key] = item
    return entries

ja = resources("values")
en = resources("values-en")
for key, item in ja.items():
    if key[0] in ("string","string-array") and item.get("translatable") != "false" and not key[1].startswith("ringping_"):
        require(key in en, f"missing English key {key}")
        require(len(item)==len(en[key]), f"array size mismatch {key}")
for file in res.rglob("*.xml"):
    ET.parse(file)
manifest = ET.parse(source/"AndroidManifest.xml").getroot()
app = manifest.find("application")
require(app.get(android+"allowBackup")=="false","unexpected backup policy")
require(app.get(android+"label")=="@string/app_name","unexpected application label")
allowed={".MainActivity",".RingTile",".AutomationActivity"}
for component in app:
    if component.tag not in ("service","activity","receiver"):
        continue
    name=component.get(android+"name")
    require(component.get(android+"exported") == ("true" if name in allowed else "false"),f"check visibility: {name}")
    if name==".RingTile":
        require(component.get(android+"permission")=="android.permission.BIND_QUICK_SETTINGS_TILE","tile permission")
    if name in (".RingListener",".MainActivity"):
        require(component.get(android+"label")=="@string/app_name","unexpected component label")
jar=root/"gradle/wrapper/gradle-wrapper.jar"
require(hashlib.sha256(jar.read_bytes()).hexdigest()=="2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046","Gradle wrapper checksum")
gradle=(root/"app/build.gradle.kts").read_text()
version=re.search(r'versionName="([^"]+)"',gradle)[1]
readme=(root/"README.md").read_text()
require(re.search(r'<h1[^>]*>.*?RingSyncLink\s*</h1>',readme,re.S),"README title")
for image in re.findall(r'<img src="(docs/images/[^"]+)"',readme):
    ET.parse(root/image)
require(version in (root/"docs"/"USER_GUIDE.md").read_text().splitlines()[0],"user guide version")
if (root/".git").exists():
    tracked=subprocess.check_output(["git","ls-files","-z"],cwd=root).decode().split("\0")
    for f in filter(None,tracked):
        require(not f.endswith((".apk",".p12",".jks",".keystore",".rsl",".idsig",".dex",".pem",".key",".b64",".pfx",".bin",".zip","relay_local.xml","/pass")),"private/build file in Git index")
print("Manifest, XML, translation keys, Gradle wrapper, public file boundaries and version OK:",version)
