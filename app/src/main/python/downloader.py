import json, os
import yt_dlp

def download_audio(url, output_dir):
    os.makedirs(output_dir, exist_ok=True)
    for name in os.listdir(output_dir):
        path = os.path.join(output_dir, name)
        if os.path.isfile(path):
            try: os.remove(path)
            except OSError: pass
    opts = {
        "format": "bestaudio/best",
        "outtmpl": os.path.join(output_dir, "source.%(ext)s"),
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "writethumbnail": True,
        "overwrites": True,
    }
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
    files = [os.path.join(output_dir, n) for n in os.listdir(output_dir)]
    image_exts = (".jpg", ".jpeg", ".png", ".webp", ".avif")
    thumb = next((p for p in files if p.lower().endswith(image_exts)), None)
    audio = next((p for p in files if os.path.isfile(p) and p != thumb), None)
    if not audio:
        raise RuntimeError("No se encontró el audio descargado.")
    return json.dumps({
        "audio": audio,
        "thumbnail": thumb or "",
        "title": info.get("title") or "Audio",
        "artist": info.get("artist") or info.get("uploader") or ""
    }, ensure_ascii=False)
