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


def _download_with_fallbacks(url, opts):
    # Some YouTube videos expose different formats to different player clients.
    # Try clients that can provide muxed streams on Android, then yt-dlp defaults.
    clients = (["android_vr"], ["ios"], ["web_safari"], None)
    last_error = None
    for client in clients:
        attempt = dict(opts)
        if client:
            attempt["extractor_args"] = {
                "youtube": {"player_client": client}
            }
        else:
            attempt.pop("extractor_args", None)
        try:
            with yt_dlp.YoutubeDL(attempt) as ydl:
                return ydl.extract_info(url, download=True)
        except Exception as exc:
            last_error = exc
    raise RuntimeError(
        "YouTube no ofreció formatos descargables para este enlace. "
        "Puede ser una restricción temporal del vídeo o de YouTube. "
        "Detalle: " + str(last_error)
    )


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
        "format": "bestaudio/best",
        "outtmpl": os.path.join(job_dir, "source.%(ext)s"),
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "writethumbnail": True,
        "overwrites": True,
    }
    info = _download_with_fallbacks(url, opts)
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


def download_video(url, output_dir, quality="720p"):
    job_dir = _new_job_dir(output_dir, "video_")
    height = {"360p": 360, "480p": 480, "720p": 720, "1080p": 1080}.get(quality)
    limit = f"[height<={height}]" if height else ""
    # Prefer H.264 in an MP4 container so Android can mux the video
    # without requiring a software video encoder such as libx264.
    video_opts = {
        "format": (
            f"bestvideo[ext=mp4][vcodec^=avc1]{limit}/"
            f"bestvideo[ext=mp4]{limit}/"
            f"bestvideo{limit}[ext=mp4]"
        ),
        "outtmpl": os.path.join(job_dir, "video.%(ext)s"),
        "noplaylist": True, "quiet": True, "no_warnings": True, "overwrites": True,
    }
    audio_opts = {
        "format": "bestaudio[ext=m4a]/bestaudio",
        "outtmpl": os.path.join(job_dir, "audio.%(ext)s"),
        "noplaylist": True, "quiet": True, "no_warnings": True, "overwrites": True,
    }
    video_info = _download_with_fallbacks(url, video_opts)
    audio_info = _download_with_fallbacks(url, audio_opts)
    video_path = _downloaded_file(video_info, job_dir)
    audio_path = _downloaded_file(audio_info, job_dir)
    if not video_path or not audio_path or video_path == audio_path:
        raise RuntimeError("YouTube no entregó las pistas de vídeo y audio.")
    return json.dumps({
        "video": video_path, "audio": audio_path,
        "title": video_info.get("title") or "Video",
        "ext": os.path.splitext(video_path)[1].lower().lstrip(".") or "bin",
        "workdir": job_dir
    }, ensure_ascii=False)
