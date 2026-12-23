"""Normalize only documented benign defaults/order for exact Play track state."""
import copy
from play_release_identity import canonical_digest

def canonical_track(track):
    if not isinstance(track,dict) or set(track)-{"track","releases"} or not isinstance(track.get("track"),str):
        raise ValueError("Malformed track resource")
    releases=track.get("releases",[])
    if not isinstance(releases,list):
        raise ValueError("Malformed track release list")
    normalized=[]
    seen=set()
    allowed={"name","versionCodes","status","userFraction","releaseNotes","inAppUpdatePriority","countryTargeting"}
    for r in releases:
        if not isinstance(r,dict) or set(r)-allowed:
            raise ValueError("Unexpected track release field")
        codes=r.get("versionCodes",[])
        if not isinstance(codes,list) or len(codes)!=1 or not isinstance(codes[0],str) or not codes[0].isdecimal() or int(codes[0])<=0 or codes[0] in seen:
            raise ValueError("Complex/duplicate version codes")
        seen.add(codes[0])
        notes=r.get("releaseNotes",[])
        if not isinstance(notes,list) or any(not isinstance(n,dict) or set(n)!={"language","text"} for n in notes):
            raise ValueError("Malformed release notes")
        result={"versionCodes":codes,"status":r.get("status"),"name":r.get("name",""),
                "releaseNotes":sorted(notes,key=lambda n:n["language"]),"inAppUpdatePriority":r.get("inAppUpdatePriority",0)}
        for k in ("userFraction","countryTargeting"):
            if r.get(k) is not None:result[k]=copy.deepcopy(r[k])
        normalized.append(result)
    return {"track":track["track"],"releases":sorted(normalized,key=lambda r:int(r["versionCodes"][0]))}

def track_digest(track):
    return canonical_digest(canonical_track(track))

def tracks_equal(left,right):
    return canonical_track(left)==canonical_track(right)
