"""Check the offline audio license catalog, localized component descriptions and APK assets."""
from collections import Counter
import json
from pathlib import Path
import re
import tomllib
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
CATALOG = "audio_licenses.json"
VERSION_KEYS = ("onnxruntime", "jump3r", "libusb", "libflac")
LICENSE_PATH = re.compile(r"(?:models|licenses)/[A-Z0-9_]+_LICENSE\.txt")


def validate_catalog(entries, sources):
    if not isinstance(entries, list) or len(entries) < 6:
        raise ValueError("Incomplete audio license catalog")
    paths, names, versions = set(), set(), set()
    for entry in entries:
        path, name = entry["asset"], entry["name"]
        if not LICENSE_PATH.fullmatch(path) or path in paths or name in names:
            raise ValueError(f"Invalid or duplicate license entry: {entry}")
        if not name.strip() or not entry["license"].strip() or entry.keys() - {"asset", "name", "license", "version"}:
            raise ValueError(f"Invalid license metadata: {entry}")
        paths.add(path)
        names.add(name)
        if "version" in entry:
            if entry["version"] in versions:
                raise ValueError(f"Duplicate version reference: {entry}")
            versions.add(entry["version"])
    if paths != set(sources):
        raise ValueError(f"Catalog differs from source license assets: {paths ^ set(sources)}")
    if versions != set(VERSION_KEYS):
        raise ValueError(f"Unexpected audio version references: {versions}")


def source_assets():
    sources = {}
    for module in ("core/audio", "core/transcribe"):
        base = ROOT / module / "src/main/assets"
        for path in base.rglob("*_LICENSE.txt"):
            key = path.relative_to(base).as_posix()
            data = path.read_bytes()
            if key in sources or not data.decode("utf-8").strip():
                raise ValueError(f"Duplicate or empty license: {path}")
            sources[key] = data
    app = ROOT / "app/src/main"
    catalog = (app / "assets" / CATALOG).read_bytes()
    entries = json.loads(catalog)
    validate_catalog(entries, sources)
    with (ROOT / "gradle/libs.versions.toml").open("rb") as file:
        versions = tomllib.load(file)["versions"]
    for folder in ("values", "values-b+zh+Hans", "values-b+zh+Hant", "values-ja", "values-es", "values-ko"):
        xml = ElementTree.parse(app / "res" / folder / "strings.xml")
        body = xml.findtext("string[@name='components_transcribe_body']", "")
        for entry in entries:
            name, spdx = entry["name"], entry["license"]
            version = entry.get("version")
            text = body.partition(name)[2]
            if not text or spdx not in text.split(")", 1)[0].split("）", 1)[0]:
                raise ValueError(f"{folder}: missing {name} ({spdx})")
            if version:
                placeholder = f"%{VERSION_KEYS.index(version) + 1}$s"
                if not versions.get(version) or placeholder not in text.split(spdx, 1)[0]:
                    raise ValueError(f"{folder}: missing {version} version for {name}")
    return {CATALOG: catalog, **sources}


def check_apk(package, sources):
    names = Counter(package.namelist())
    for path, expected in sources.items():
        asset = "assets/" + path
        if names[asset] != 1 or package.read(asset) != expected:
            raise ValueError(f"{package.filename}: missing, duplicated or changed {asset}")
    for name in names:
        if name.startswith(("assets/models/", "assets/licenses/")) and name.endswith("_LICENSE.txt"):
            if name.removeprefix("assets/") not in sources:
                raise ValueError(f"{package.filename}: uncatalogued {name}")


if __name__ == "__main__":
    print(f"Verified {len(source_assets()) - 1} audio licenses and six localized descriptions.")
