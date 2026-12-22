import json, os
import yt_dlp


def preview_video(url):
    opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
    }
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)
    thumbnails = info.get("thumbnails") or []
    thumbnail = info.get("thumbnail") or ""
    if thumbnails:
        usable = [item for item in thumbnails if item.get("url")]
        if usable:
            thumbnail = usable[-1].get("url") or thumbnail
    return json.dumps({
        "title": info.get("title") or "Vídeo",
        "thumbnail": thumbnail,
    }, ensure_ascii=False)

def download_audio(url, output_dir):
    os.makedirs(output_dir, exist_ok=True)
    for name in os.listdir(output_dir):
        path = os.path.join(output_dir, name)
        if os.path.isfile(path):
            try: os.remove(path)
            except OSError: pass
    opts = {
        "format": "bestaudio[ext=m4a]/bestaudio[ext=webm]/best[ext=mp4]/best",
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


def download_video(url, output_dir):
    os.makedirs(output_dir, exist_ok=True)
    for name in os.listdir(output_dir):
        path = os.path.join(output_dir, name)
        if os.path.isfile(path):
            try:
                os.remove(path)
            except OSError:
                pass
    opts = {
        "format": "best[ext=mp4]/best",
        "outtmpl": os.path.join(output_dir, "%(title).80s.%(ext)s"),
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "overwrites": True,
    }
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
        candidates = []
        for item in info.get("requested_downloads") or []:
            candidate = item.get("filepath")
            if candidate:
                candidates.append(candidate)
        prepared = info.get("_filename")
        if prepared:
            candidates.append(prepared)
        candidates.extend(
            os.path.join(output_dir, name)
            for name in os.listdir(output_dir)
            if os.path.isfile(os.path.join(output_dir, name))
        )
        video_path = next(
            (path for path in candidates if os.path.isfile(path) and
             os.path.splitext(path)[1].lower() in (".mp4", ".mkv", ".webm", ".mov")),
            None
        )
        if not video_path:
            raise RuntimeError("No se encontró el vídeo final descargado.")
        extension = os.path.splitext(video_path)[1].lower().lstrip(".") or "mp4"
        return json.dumps({
            "video": video_path,
            "title": info.get("title") or "Video",
            "ext": extension
        }, ensure_ascii=False)
