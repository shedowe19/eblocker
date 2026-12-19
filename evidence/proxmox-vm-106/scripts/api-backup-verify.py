import json, ssl, urllib.request, urllib.error, os
BASE="https://10.0.17.90:3443"; ctx=ssl._create_unverified_context()
def req(method, path, data=None, token=None, headers=None, raw=False):
    h={}
    if token: h["Authorization"]="Bearer "+token
    body=None
    if data is not None:
        if isinstance(data,(bytes,bytearray)):
            body=bytes(data); h.setdefault("Content-Type","application/octet-stream")
        else:
            body=json.dumps(data).encode(); h.setdefault("Content-Type","application/json")
    if headers: h.update(headers)
    r=urllib.request.Request(BASE+path,data=body,headers=h,method=method)
    try:
        with urllib.request.urlopen(r,timeout=120,context=ctx) as resp:
            b=resp.read()
            if raw: return resp.status,b
            try: return resp.status,json.loads(b.decode())
            except: return resp.status,b.decode(errors="replace")
    except urllib.error.HTTPError as e:
        return e.code,e.read().decode(errors="replace")
st,tok=req("GET","/api/adminconsole/authentication/token/ADMINCONSOLE"); token=tok["token"]
data=open("/var/lib/eblocker-vm/evidence/proxmox-vm-106/backup/eblocker-backup-test.eblcfg","rb").read()
st,body=req("PUT","/api/configbackup/upload",data,token=token)
print("upload",st,str(body)[:300])
if st==200:
    ref=body["fileReference"]
    st2,b2=req("POST","/api/configbackup/verify",{"fileReference":ref,"password":"TestBackupPass-2026!","clientFileName":"eblocker-backup-test.eblcfg"},token=token)
    print("verify_correct",st2,str(b2)[:400])
    st3,b3=req("POST","/api/configbackup/verify",{"fileReference":ref,"password":"WrongPassword!","clientFileName":"eblocker-backup-test.eblcfg"},token=token)
    print("verify_wrong",st3,str(b3)[:300])
    res={"upload":st,"verifyCorrectStatus":st2,"verifyCorrect":b2,"verifyWrongStatus":st3,"verifyWrong":b3}
    open("/var/lib/eblocker-vm/evidence/proxmox-vm-106/backup/backup-verify-result.json","w").write(json.dumps(res,indent=2))
