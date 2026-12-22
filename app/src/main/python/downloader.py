import json
import os
import tempfile
import yt_dlp


def _new_job_dir(output_dir, prefix):
    os.makedirs(output_dir, exist_ok=True)
    return tempfile.mkdtemp(prefix=prefix, dir=output_dir)


def _downloaded_file(info, job_dir, image_exts=()):
    requested = info.get("requested_downloads") or []
    candidates = [item.get("filepath") for item in requested if item.get("filepath")]
    candidates.extend(
        os.path.join(job_dir, name)
        for name in os.listdir(job_dir)
        if os.path.isfile(os.path.join(job_dir, name))
    )
    for path in candidates:
        if not os.path.isfile(path):
            continue
        if image_exts and os.path.splitext(path)[1].lower() in image_exts:
            continue
        if os.path.getsize(path) > 0:
            return path
    return None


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
    job_dir = _new_job_dir(output_dir, "audio_")
    opts = {
        # Select one already-muxed stream; FFmpegKit performs MP3 conversion in Android.
        "format": "bestaudio/best",
        "outtmpl": os.path.join(job_dir, "source.%(ext)s"),
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "writethumbnail": True,
        "overwrites": True,
    }
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
    image_exts = (".jpg", ".jpeg", ".png", ".webp", ".avif")
    thumb = next(
        (os.path.join(job_dir, name) for name in os.listdir(job_dir)
         if name.lower().endswith(image_exts) and os.path.isfile(os.path.join(job_dir, name))),
        None
    )
    audio = _downloaded_file(info, job_dir, image_exts)
    if not audio:
        raise RuntimeError("YouTube no entregó un archivo de audio descargable.")
    return json.dumps({
        "audio": audio,
        "thumbnail": thumb or "",
        "title": info.get("title") or "Audio",
        "artist": info.get("artist") or info.get("uploader") or "",
        "workdir": job_dir
    }, ensure_ascii=False)


def download_video(url, output_dir):
    job_dir = _new_job_dir(output_dir, "video_")
    opts = {
        # 'best' is a single file containing video+audio; no external FFmpeg merge.
        "format": "best",
        "outtmpl": os.path.join(job_dir, "video.%(ext)s"),
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "overwrites": True,
    }
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
    video_path = _downloaded_file(info, job_dir)
    if not video_path:
        raise RuntimeError("YouTube no entregó un archivo de vídeo con sonido.")
    return json.dumps({
        "video": video_path,
        "title": info.get("title") or "Video",
        "ext": os.path.splitext(video_path)[1].lower().lstrip(".") or "bin",
        "workdir": job_dir
    }, ensure_ascii=False)
