# -*- coding: utf-8 -*-
"""去水印：抖音 / 快手 / B站，公开接口实现，无需任何第三方 token。

对应轻抖小程序里 `pages/waterMarkNew` 做的事：把分享链接解析成无水印直链。
抖音关键一步是把 CDN 上的 `playwm`（带水印）改写成 `play`（无水印）。
"""
import json
import re
import ssl
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

UA_MOBILE = (
    "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) "
    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1"
)
UA_PC = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
CTX = ssl.create_default_context()
CTX.check_hostname = False
CTX.verify_mode = ssl.CERT_NONE


def http(url, referer=None, ua=UA_MOBILE, data=None, headers=None):
    request = urllib.request.Request(
        url,
        data=data,
        headers={
            "User-Agent": ua,
            "Accept": "*/*",
            "Accept-Language": "zh-CN,zh;q=0.9",
            **({"Referer": referer} if referer else {}),
            **(headers or {}),
        },
    )
    with urllib.request.urlopen(request, timeout=25, context=CTX) as response:
        return response.read(), response.geturl()


def text(url, **kwargs):
    return http(url, **kwargs)[0].decode("utf-8", "replace")


def safe_name(text_value, fallback="video"):
    cleaned = re.sub(r"[\\/:*?\"<>|\r\n\t]+", "_", (text_value or "").strip())
    cleaned = cleaned.strip("._ ") or fallback
    return cleaned[:60]


def save(url, target_dir, name, referer, ua=UA_MOBILE):
    """Download one URL (follows the 302 to the CDN) and return the saved path."""
    Path(target_dir).mkdir(parents=True, exist_ok=True)
    request = urllib.request.Request(
        url,
        headers={
            "User-Agent": ua,
            "Accept": "*/*",
            "Referer": referer,
        },
    )
    with urllib.request.urlopen(request, timeout=60, context=CTX) as response:
        content_type = response.headers.get("Content-Type", "")
        suffix = ".mp4"
        if "image/jpeg" in content_type:
            suffix = ".jpg"
        elif "image/png" in content_type:
            suffix = ".png"
        elif "image/webp" in content_type:
            suffix = ".webp"
        elif "image" in content_type:
            suffix = ".jpg"
        path = Path(target_dir) / (name + suffix)
        index = 1
        while path.exists():
            path = Path(target_dir) / ("%s_%d%s" % (name, index, suffix))
            index += 1
        written = 0
        with open(path, "wb") as handle:
            while True:
                chunk = response.read(256 * 1024)
                if not chunk:
                    break
                handle.write(chunk)
                written += len(chunk)
    if written == 0:
        try:
            path.unlink()
        except OSError:
            pass
        raise ValueError("空文件")
    return path


def detect(raw):
    low = raw.lower()
    if "b23.tv" in low or "bili" in low or re.search(r"\bbv[0-9a-z]{10}\b", low):
        return "bilibili"
    if "kuaishou" in low or "chenzhongtech" in low:
        return "kuaishou"
    if "douyin" in low or "iesdouyin" in low:
        return "douyin"
    return ""


def first_url(raw):
    """分享文案里挑出真正的链接（前面常带 '5.33 复制打开抖音…' 之类的口水话）。"""
    match = re.search(r"https?://[^\s]+", raw or "")
    if not match:
        return ""
    return match.group(0).rstrip("，。；、）】》\"'")


def douyin(raw):
    url = first_url(raw) or raw.strip()
    if "v.douyin.com" in url:
        _, url = http(url, ua=UA_MOBILE)
    match = re.search(r"(\d{15,25})", url)
    if not match:
        raise SystemExit("没有从链接里找到抖音作品 ID")
    aweme_id = match.group(1)
    page = text(
        "https://www.iesdouyin.com/share/video/%s/" % aweme_id,
        referer="https://www.iesdouyin.com/",
    )
    marker = "_ROUTER_DATA"
    index = page.find(marker)
    if index < 0:
        raise SystemExit("分享页没有返回数据（可能需要登录 Cookie）")
    start = page.find("{", index)
    depth = 0
    in_string = False
    escaped = False
    end = start
    for position in range(start, len(page)):
        char = page[position]
        if in_string:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                in_string = False
            continue
        if char == '"':
            in_string = True
        elif char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                end = position + 1
                break
    data = json.loads(page[start:end])
    loader = data.get("loaderData") or {}
    item = None
    for value in loader.values():
        if not isinstance(value, dict):
            continue
        info = value.get("videoInfoRes") or {}
        items = info.get("item_list") or []
        if items:
            item = items[0]
            break
    if not item:
        raise SystemExit("分享页里没有作品数据")
    video = item.get("video") or {}
    play = video.get("play_addr") or {}
    raw_uri = play.get("uri")
    if isinstance(raw_uri, list):
        uris = raw_uri
    elif isinstance(raw_uri, str) and raw_uri:
        uris = [raw_uri]
    else:
        uris = []
    urls = play.get("url_list") or []
    result = {
        "platform": "douyin",
        "id": item.get("aweme_id", aweme_id),
        "title": (item.get("desc") or "").strip(),
        "author": (item.get("author") or {}).get("nickname", ""),
        "cover": ((item.get("video") or {}).get("cover") or {}).get("url_list", [""])[0],
        "urls": [],
        "images": [],
    }
    for candidate in urls:
        if candidate:
            result["urls"].append(
                candidate.replace("/playwm/", "/play/").replace("&watermark=1", "")
            )
    for uri in uris:
        if not isinstance(uri, str) or len(uri) < 8:
            continue
        if uri.startswith("http"):
            result["urls"].append(uri)
        elif len(uri) > 20:
            result["urls"].append(
                "https://aweme.snssdk.com/aweme/v1/play/"
                "?video_id=%s&ratio=720p&line=0" % uri
            )
    seen = set()
    deduped = []
    for url in result["urls"]:
        if url in seen:
            continue
        seen.add(url)
        deduped.append(url)
    result["urls"] = deduped
    for image in (item.get("images") or item.get("image_infos") or []):
        gallery = image.get("url_list") or []
        if gallery:
            result["images"].append(gallery[0])
    return result


def kuaishou(raw):
    url = first_url(raw) or raw.strip()
    if "v.kuaishou.com" in url:
        _, url = http(url, ua=UA_MOBILE)
    match = re.search(r"/(?:short-video|fw/photo|photo)/([A-Za-z0-9_-]{6,40})", url)
    if not match:
        raise SystemExit("没有从链接里找到快手作品 ID")
    photo_id = match.group(1)
    page = text("https://www.kuaishou.com/short-video/%s" % photo_id,
                referer="https://www.kuaishou.com/", ua=UA_PC)
    marker = "__APOLLO_STATE__="
    index = page.find(marker)
    if index < 0:
        raise SystemExit("快手页面没有 Apollo 数据（可能需要登录）")
    start = page.find("{", index)
    depth = 0
    in_string = False
    escaped = False
    end = start
    for position in range(start, len(page)):
        char = page[position]
        if in_string:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                in_string = False
            continue
        if char == '"':
            in_string = True
        elif char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                end = position + 1
                break
    state = json.loads(page[start:end])
    queue = [state]
    found = None
    while queue and not found:
        node = queue.pop(0)
        if isinstance(node, list):
            queue.extend(node)
            continue
        if not isinstance(node, dict):
            continue
        if node.get("mainMvUrls") or node.get("photoUrl"):
            node_id = str(node.get("photoId") or node.get("id") or "")
            if not node_id or node_id == photo_id:
                found = node
                break
        queue.extend(v for v in node.values() if isinstance(v, (dict, list)))
    if not found:
        raise SystemExit("Apollo 数据里没有这个作品的播放地址")
    urls = [item.get("url") for item in (found.get("mainMvUrls") or []) if item.get("url")]
    if not urls and found.get("photoUrl"):
        urls = [found["photoUrl"]]
    return {
        "platform": "kuaishou",
        "id": found.get("photoId", photo_id),
        "title": found.get("caption", ""),
        "author": (found.get("user") or {}).get("name", ""),
        "cover": ((found.get("coverUrls") or [{}])[0]).get("url", ""),
        "urls": urls,
        "images": [],
    }


def bilibili(raw):
    match = re.search(r"(BV[0-9A-Za-z]{10})", raw)
    bvid = match.group(1) if match else ""
    if not bvid and "b23.tv" in raw:
        _, final = http(first_url(raw) or raw.strip().split()[0],
                        referer="https://www.bilibili.com/")
        match = re.search(r"(BV[0-9A-Za-z]{10})", final)
        bvid = match.group(1) if match else ""
    if not bvid:
        raise SystemExit("没有找到 B站 BV 号")
    view = json.loads(text(
        "https://api.bilibili.com/x/web-interface/view?bvid=%s" % bvid,
        referer="https://www.bilibili.com/", ua=UA_PC,
    ))
    if view.get("code") != 0:
        raise SystemExit("B站 view 接口失败：%s" % view.get("message"))
    data = view["data"]
    cid = data.get("cid")
    play = json.loads(text(
        "https://api.bilibili.com/x/player/playurl?bvid=%s&cid=%s&qn=80&fnval=0"
        % (bvid, cid),
        referer="https://www.bilibili.com/", ua=UA_PC,
    ))
    urls = []
    if play.get("code") == 0:
        for part in (play.get("data") or {}).get("durl") or []:
            if part.get("url"):
                urls.append(part["url"])
    return {
        "platform": "bilibili",
        "id": bvid,
        "title": data.get("title", ""),
        "author": (data.get("owner") or {}).get("name", ""),
        "cover": data.get("pic", ""),
        "urls": urls,
        "images": [],
    }


PARSERS = {"douyin": douyin, "kuaishou": kuaishou, "bilibili": bilibili}


def parse(raw):
    platform = detect(raw)
    if not platform:
        raise SystemExit("无法识别平台，支持抖音 / 快手 / B站链接")
    return PARSERS[platform](raw)


def main(argv):
    download = False
    out_dir = "去水印输出"
    links = []
    index = 0
    while index < len(argv):
        item = argv[index]
        if item in ("-d", "--download"):
            download = True
        elif item in ("-o", "--out"):
            index += 1
            if index < len(argv):
                out_dir = argv[index]
        elif item in ("-h", "--help"):
            print(__doc__)
            print("用法: python tools/dewatermark.py [-d] [-o 目录] <分享链接或BV号> [...]")
            return 0
        else:
            links.append(item)
        index += 1
    if not links:
        print(__doc__)
        print("用法: python tools/dewatermark.py [-d] [-o 目录] <分享链接或BV号> [...]")
        return 2
    for raw in links:
        try:
            result = parse(raw)
        except SystemExit as error:
            print("[失败] %s -> %s" % (raw[:60], error))
            continue
        print("=" * 70)
        print("平台：%s   作者：%s" % (result["platform"], result["author"]))
        print("标题：%s" % result["title"][:80])
        print("无水印直链：")
        for url in result["urls"][:4]:
            print("   ", url)
        for url in result["images"][:9]:
            print("    图片:", url)
        if not result["urls"] and not result["images"]:
            print("   （没有拿到直链，可能需要登录 Cookie）")
            continue
        if download:
            referer = "https://www.bilibili.com/" if result["platform"] == "bilibili" \
                else ("https://www.kuaishou.com/" if result["platform"] == "kuaishou"
                      else "https://www.douyin.com/")
            name = safe_name(result["title"], result["id"] or "video")
            saved = []
            video_urls = [] if result["images"] else result["urls"][:1]
            for url in video_urls:
                try:
                    saved.append(save(url, out_dir, name, referer))
                except Exception as error:
                    print("   下载失败:", error)
            for position, url in enumerate(result["images"][:36], start=1):
                try:
                    saved.append(save(url, out_dir, "%s_%02d" % (name, position), referer))
                except Exception as error:
                    print("   图片下载失败:", error)
            for path in saved:
                print("   已保存:", path, "%.1f MB" % (path.stat().st_size / 1048576.0))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
