import sys, zipfile, json, io
path = sys.argv[1]
z = zipfile.ZipFile(path)
print("entries", len(z.namelist()))
for info in z.infolist():
    print(" ", info.filename, info.file_size, info.compress_size)
print("manifest:")
print(z.read("META-INF/MANIFEST.MF").decode(errors="replace").strip())
print("signature_entries", [n for n in z.namelist() if n.startswith("META-INF/") and n != "META-INF/MANIFEST.MF"])
for name in z.namelist():
    if not name.startswith("eblocker-config/") or not name.endswith(".json"):
        continue
    try:
        d = json.loads(z.read(name))
    except Exception as e:
        print(name, "json_error", e); continue
    def summarize(v, depth=0):
        if isinstance(v, dict):
            return {k: summarize(x, depth+1) for k, x in list(v.items())[:12]}
        if isinstance(v, list):
            return [summarize(x, depth+1) for x in v[:2]] + ([f"...({len(v)} items)"] if len(v)>2 else [])
        if isinstance(v, str):
            if len(v) > 60:
                return f"<str len={len(v)} sha256ish>"
            return v
        return v
    print("---", name)
    print(json.dumps(summarize(d), indent=1)[:2500])
