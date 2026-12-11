"""DukanManager Desktop — Firebase placeholder config.

ASLI CONFIG YAHAN NAHI HAI — aur is tracked file me asli config mat daalo.
Sync ke liye isi folder me `config_local.py` banao (gitignored hai) aur usme
apne Firebase project ki **Web app** config rakho:
    FIREBASE_WEB_CONFIG = {"apiKey": "...", "authDomain": "...",
                           "projectId": "...", "appId": "..."}
(Firebase Console → Project settings → Your apps → Web.)
Pure steps repo root ki README.md ke "Firebase setup" hisse me hain.

Jab tak neeche wali values placeholder hain, FIREBASE_CONFIGURED False rahega
aur app sirf Local mode me chalega — saare features chalenge, sync band rahega.
"""

FIREBASE_WEB_CONFIG = {
    "apiKey": "REPLACE-WITH-YOUR-WEB-API-KEY",
    "authDomain": "REPLACE-WITH-YOUR-PROJECT-ID.firebaseapp.com",
    "projectId": "REPLACE-WITH-YOUR-PROJECT-ID",
    "appId": "1:000000000000:web:0000000000000000000000",
}

try:
    from config_local import FIREBASE_WEB_CONFIG as _LOCAL_CONFIG
    if isinstance(_LOCAL_CONFIG, dict) and _LOCAL_CONFIG:
        FIREBASE_WEB_CONFIG = _LOCAL_CONFIG
except Exception:
    pass

FIREBASE_CONFIGURED = (
    "REPLACE" not in str(FIREBASE_WEB_CONFIG.get("apiKey", "REPLACE"))
    and "REPLACE" not in str(FIREBASE_WEB_CONFIG.get("projectId", "REPLACE"))
)

# Local SQLite file (isi folder me banti hai).
DB_FILENAME = "dukanmanager.db"
