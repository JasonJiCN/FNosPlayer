#!/usr/bin/env python3
"""Read-only smoke probe for the fnOS / Feiniu media API used by the Android app.

Credentials are read from environment variables and are never written to disk:
    FN_SERVER=https://nas.bcifan.online:4667 \
    FN_USERNAME=jason FN_PASSWORD='...' python3 scripts/api_probe.py
"""
import hashlib
import json
import os
import random
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

DEFAULT_SERVER = "https://nas.bcifan.online:4667"
DEFAULT_USERNAME = "jason"
SIGN_SECRET = "NDzZTVxnRKP8Z0jXg1VAMonaG8akvh"
SIGN_API_KEY = "16CCEB3D-AB42-077D-36A1-F355324E4237"
SSL_CONTEXT = ssl._create_unverified_context()  # the NAS uses a self-signed fnOS certificate


def _md5(text: str) -> str:
    return hashlib.md5(text.encode("utf-8")).hexdigest()


def _auth_header(method: str, path: str, query: str, body: str) -> str:
    if method == "GET":
        content_hash = _md5(urllib.parse.unquote(query))
    else:
        content_hash = _md5(body)
    nonce = str(random.randint(100000, 999999))
    timestamp = str(int(time.time() * 1000))
    raw = "_".join([SIGN_SECRET, path, nonce, timestamp, content_hash, SIGN_API_KEY])
    return f"nonce={nonce}&timestamp={timestamp}&sign={_md5(raw)}"


def request(server, method, path, body=None, token=None, raw=False):
    server = server.rstrip("/")
    body_text = "" if body is None else json.dumps(body, ensure_ascii=False, separators=(",", ":"))
    headers = {
        "Accept": "application/json",
        "X-Trim-Client": "web",
        "X-Trim-Client-Version": "640",
        "authx": _auth_header(method, path, "", body_text),
    }
    if token:
        headers["Authorization"] = token
    data = None
    if body is not None:
        data = body_text.encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(server + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, context=SSL_CONTEXT, timeout=25) as resp:
            payload = resp.read()
            return resp.status, (payload if raw else json.loads(payload.decode("utf-8")))
    except urllib.error.HTTPError as e:
        payload = e.read()
        try:
            return e.code, json.loads(payload.decode("utf-8"))
        except Exception:
            return e.code, payload


def main():
    server = os.environ.get("FN_SERVER", DEFAULT_SERVER)
    username = os.environ.get("FN_USERNAME", DEFAULT_USERNAME)
    password = os.environ.get("FN_PASSWORD")
    if not password:
        print("请通过 FN_PASSWORD 环境变量提供密码（不会写入任何文件）", file=sys.stderr)
        return 1

    # 1. Login
    login_body = {
        "username": username,
        "password": hashlib.sha256(password.encode("utf-8")).hexdigest(),
        "app_name": "trimemedia-web",
    }
    _, login = request(server, "POST", "/v/api/v2/user/loginByPassword", login_body)
    if login.get("code") != 0:
        print("登录失败:", login)
        return 1
    token = login["data"]["token"]
    print("登录成功: token 长度", len(token))

    # 1b. Online favorites (read-only)
    _, favorites = request(server, "POST", "/v/api/v1/favorite/list", {}, token=token)
    favorite_data = favorites.get("data") or {}
    favorite_list = favorite_data.get("list") or []
    print("线上收藏: total =", favorite_data.get("total"), "返回", len(favorite_list), "项",
          "示例:", [(x.get("title"), x.get("type")) for x in favorite_list[:3]])

    # 2. Libraries
    _, libraries = request(server, "GET", "/v/api/v1/mediadb/list", token=token)
    libs = libraries.get("data") or []
    print("媒体库:", [(x.get("guid"), x.get("title")) for x in libs])
    if not libs:
        return 0

    # 3. Root listing of the first library (top-level items only)
    first = libs[0]
    root_body = {
        "ancestor_guid": first["guid"],
        "tags": {"type": ["Movie", "TV", "Directory", "Video"]},
        "exclude_grouped_video": 1,
        "sort_type": "Desc",
        "page": 1,
        "page_size": 100,
    }
    _, root = request(server, "POST", "/v/api/v1/item/list", root_body, token=token)
    data = root.get("data") or {}
    items = data.get("list") or []
    print("根目录:", first["title"], "total =", data.get("total"), "返回", len(items), "项")
    for it in items[:8]:
        print("  -", it.get("type"), it.get("guid"), it.get("title"))

    # 4. Playback resolution for the first leaf item, or the first child of the first directory/TV
    target = None
    for it in items:
        if it.get("type") in ("Movie", "Video", "Episode"):
            target = it
            break
    if target is None:
        for it in items:
            if it.get("type") in ("TV", "Directory", "Season"):
                parent = it.get("single_child_guid") or it.get("guid")
                _, children = request(server, "POST", "/v/api/v1/item/list",
                                      {"parent_guid": parent, "page": 1, "page_size": 20}, token=token)
                child_items = (children.get("data") or {}).get("list") or []
                print("目录", it.get("title"), "子项", len(child_items))
                for child in child_items:
                    if child.get("type") in ("Movie", "Video", "Episode"):
                        target = child
                        break
                if target:
                    break
    if target is None:
        print("未找到可测试的播放条目")
        return 0

    _, info_res = request(server, "POST", "/v/api/v1/play/info", {"item_guid": target["guid"]}, token=token)
    info = info_res.get("data") or {}
    print("播放信息:", target["title"], "type =", info.get("type"), "media_guid =", info.get("media_guid"))
    _, stream_res = request(server, "GET", f"/v/api/v1/stream/list/{info.get('guid')}", token=token)
    streams = stream_res.get("data") or {}
    vstream = (streams.get("video_streams") or [{}])[0]
    astream = (streams.get("audio_streams") or [{}])[0]
    play_body = {
        "media_guid": info["media_guid"],
        "video_guid": info["video_guid"],
        "audio_guid": info["audio_guid"],
        "subtitle_guid": "",
        "video_encoder": "h264",
        "audio_encoder": "aac",
        "resolution": vstream.get("resolution_type") or "Others",
        "bitrate": 0,
        "startTimestamp": 0,
        "channels": astream.get("channels") or 2,
    }
    _, play = request(server, "POST", "/v/api/v1/play/play", play_body, token=token)
    link = (play.get("data") or {}).get("play_link")
    print("play.play code =", play.get("code"), "play_link =", link)
    if not link:
        return 1
    status, manifest = request(server, "GET", link, token=token, raw=True)
    text = manifest.decode("utf-8", errors="replace")
    segments = [line for line in text.splitlines() if line and not line.startswith("#")]
    print("HLS 清单 HTTP", status, "分片数", len(segments), "前两行:", text.splitlines()[:6])
    if segments:
        base = link.rsplit("/", 1)[0] + "/"
        status, seg = request(server, "GET", base + segments[0], token=token, raw=True)
        print("首个分片 HTTP", status, "字节数", len(seg))
    return 0


if __name__ == "__main__":
    sys.exit(main())
