"""DukanManager Desktop — Firebase placeholder config.

ASLI CONFIG YAHAN NAHI HAI. Sync chalane ke liye apne Firebase project ki
**Web app** config yahan daalo (Firebase Console → Project settings → Your apps → Web).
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

FIREBASE_CONFIGURED = (
    "REPLACE" not in FIREBASE_WEB_CONFIG["apiKey"]
    and "REPLACE" not in FIREBASE_WEB_CONFIG["projectId"]
)

# Local SQLite file (isi folder me banti hai).
DB_FILENAME = "dukanmanager.db"
