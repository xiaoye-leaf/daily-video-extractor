# -*- coding: utf-8 -*-
"""Regression tests for the v1.9.0 UI and download-engine upgrades."""
import sys
import http.server
import subprocess
import tempfile
import threading
import time
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import douyin_daily as d


class SharedClient:
    """Stand-in for HttpClient that records calls on a shared list."""

    def __init__(self, state, delay=0.0):
        self.state = state
        self.delay = delay
        self.resume = True
        self.speed_limit_kbps = 0

    def clone(self):
        twin = SharedClient(self.state, self.delay)
        twin.resume = self.resume
        twin.speed_limit_kbps = self.speed_limit_kbps
        return twin

    def stream_to_file(
        self, url, path, progress=None, cancel_event=None, referer=None
    ):
        if self.delay:
            time.sleep(self.delay)
        self.state["threads"].append(threading.current_thread().name)
        self.state["calls"].append(url)
        Path(path).write_bytes(b"0" * 4096)
        if progress:
            progress(4096, 4096, 1024.0)
        return 4096, url


def make_videos(count=6):
    return [
        d.VideoMeta(
            aweme_id=str(index),
            desc=f"作品 {index}",
            create_time=1700000000 + index,
            play_urls=["https://example.com/v.mp4"],
        )
        for index in range(count)
    ]


class TestHttpClientUpgrade(unittest.TestCase):
    def test_clone_copies_limits_and_gets_its_own_opener(self):
        client = d.HttpClient(cookie="a=b", delay=0.6)
        client.resume = False
        client.speed_limit_kbps = 256
        twin = client.clone()
        self.assertEqual(twin.cookie, "a=b")
        self.assertFalse(twin.resume)
        self.assertEqual(twin.speed_limit_kbps, 256)
        self.assertIsNot(twin.opener, client.opener)
        self.assertIsNot(twin.cookiejar, client.cookiejar)

    def test_stream_signature_still_accepts_legacy_kwargs(self):
        import inspect

        params = inspect.signature(d.HttpClient.stream_to_file).parameters
        for name in (
            "url", "path", "progress", "cancel_event", "referer", "resume",
        ):
            self.assertIn(name, params)


class TestDownloaderConcurrency(unittest.TestCase):
    def test_parallel_download_keeps_input_order(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            store = d.Store(root / "app")
            state = {"calls": [], "threads": []}
            client = SharedClient(state, delay=0.05)
            downloader = d.Downloader(root / "out", store, client, concurrency=4)
            user = d.UserProfile(sec_uid="u1", nickname="用户")
            videos = make_videos(6)
            results = downloader.download_many(videos, user)
            self.assertEqual(
                [result.video.aweme_id for result in results],
                [str(index) for index in range(6)],
            )
            self.assertTrue(
                all(result.status == "downloaded" for result in results)
            )
            self.assertEqual(len(state["calls"]), 6)
            self.assertGreater(len(set(state["threads"])), 1)

    def test_single_thread_mode_uses_the_shared_client(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            store = d.Store(root / "app")
            state = {"calls": [], "threads": []}
            client = SharedClient(state)
            downloader = d.Downloader(root / "out", store, client, concurrency=1)
            user = d.UserProfile(sec_uid="u1", nickname="用户")
            results = downloader.download_many(make_videos(3), user)
            self.assertEqual([r.status for r in results], ["downloaded"] * 3)
            self.assertEqual(len(state["calls"]), 3)

    def test_cancel_short_circuits_before_any_request(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            store = d.Store(root / "app")
            state = {"calls": [], "threads": []}
            client = SharedClient(state)
            downloader = d.Downloader(root / "out", store, client, concurrency=3)
            user = d.UserProfile(sec_uid="u1", nickname="用户")
            cancel = threading.Event()
            cancel.set()
            results = downloader.download_many(make_videos(3), user, cancel)
            self.assertTrue(all(r.status == "cancelled" for r in results))
            self.assertEqual(state["calls"], [])

    def test_downloader_clamps_concurrency(self):
        with tempfile.TemporaryDirectory() as td:
            store = d.Store(Path(td) / "app")
            empty = {"calls": [], "threads": []}
            low = d.Downloader(Path(td), store, SharedClient(empty), concurrency=0)
            high = d.Downloader(
                Path(td), store, SharedClient(empty), concurrency=99
            )
            self.assertEqual(low.concurrency, 1)
            self.assertEqual(high.concurrency, 8)

    def test_resume_and_limit_are_pushed_to_the_client(self):
        with tempfile.TemporaryDirectory() as td:
            store = d.Store(Path(td) / "app")
            client = SharedClient({"calls": [], "threads": []})
            d.Downloader(
                Path(td), store, client,
                resume=False, speed_limit_kbps=512,
            )
            self.assertFalse(client.resume)
            self.assertEqual(client.speed_limit_kbps, 512)


class TestThemePalette(unittest.TestCase):
    def test_swap_and_blend(self):
        original = dict(d.UI_COLORS)
        try:
            d.apply_theme_palette(True)
            self.assertEqual(d.UI_COLORS["card"], d.UI_COLORS_DARK["card"])
            d.apply_theme_palette(False)
            self.assertEqual(d.UI_COLORS["card"], d.UI_COLORS_LIGHT["card"])
            self.assertEqual(d._hex_blend("#000000", "#ffffff", 0.5), "#808080")
            self.assertEqual(d._hex_blend("#123456", "#123456", 1.0), "#123456")
        finally:
            d.UI_COLORS.clear()
            d.UI_COLORS.update(original)

    def test_light_and_dark_share_the_same_keys(self):
        self.assertEqual(
            sorted(d.UI_COLORS_LIGHT), sorted(d.UI_COLORS_DARK)
        )


class TestUiSmoke(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if d.tk is None:
            raise unittest.SkipTest("tkinter unavailable")
        try:
            cls.root = d.tk.Tk()
            cls.root.withdraw()
        except Exception as exc:  # pragma: no cover - headless CI
            raise unittest.SkipTest(f"tk unavailable: {exc}")

    @classmethod
    def tearDownClass(cls):
        try:
            cls.root.destroy()
        except Exception:
            pass

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        store = d.Store(Path(self._tmp.name) / "app")
        self.app = d.DouyinApp(self.root, store)
        self.root.update()

    def tearDown(self):
        try:
            self.root.update()
        except Exception:
            pass
        self._tmp.cleanup()

    def test_populate_filter_and_sort(self):
        videos = make_videos(4)
        self.app._populate(videos)
        self.root.update()
        self.assertEqual(len(self.app.video_by_iid), 4)
        self.assertEqual(self.app.results_count_var.get(), "共 4 条")
        self.app.filter_var.set("作品 2")
        self.root.update()
        self.assertEqual(len(self.app.video_by_iid), 1)
        self.app.filter_var.set("")
        self.root.update()
        self.app._sort_by("desc")
        self.root.update()
        self.assertEqual(len(self.app.video_by_iid), 4)
        self.assertIn("▲", self.app.tree.heading("desc", "text"))

    def test_status_and_progress_with_parallel_jobs(self):
        videos = make_videos(3)
        self.app._populate(videos)
        self.root.update()
        self.app._mark_status(videos[0], "下载中 42%")
        self.root.update()
        self.assertEqual(self.app.tree.set("0", "status"), "下载中 42%")
        self.app.download_total = 2
        self.app.download_completed = 0
        self.app.file_progress = {"0": 0.5}
        self.app.file_speed = {"0": 2 * 1024 * 1024}
        self.app._update_progress()
        self.root.update()
        value = float(self.app.progress.cget("value"))
        self.assertAlmostEqual(value, 25.0, places=1)
        self.assertIn("1 个并行", self.app.status_var.get())
        self.assertIn("成功 0", self.app.stats_var.get())

    def test_theme_toggle_keeps_state(self):
        videos = make_videos(2)
        self.app._populate(videos)
        self.app.url_var.set("https://www.douyin.com/user/MS4wLjABAAAA")
        self.root.update()
        before = dict(self.app.status_by_id)
        self.app.toggle_theme()
        self.root.update()
        self.assertTrue(self.app.dark_mode)
        self.assertEqual(d.UI_COLORS["card"], d.UI_COLORS_DARK["card"])
        self.assertEqual(len(self.app.video_by_iid), 2)
        self.assertEqual(self.app.status_by_id, before)
        self.assertEqual(
            self.app.url_var.get(),
            "https://www.douyin.com/user/MS4wLjABAAAA",
        )
        self.app.toggle_theme()
        self.root.update()
        self.assertFalse(self.app.dark_mode)

    def test_column_widths_are_persisted(self):
        self.app._populate(make_videos(1))
        self.root.update()
        self.app.tree.column("desc", width=444)
        self.app._save_column_widths()
        self.assertEqual(self.app.settings["column_widths"]["desc"], 444)

    def test_csv_export_writes_rows(self):
        self.app._populate(make_videos(3))
        self.root.update()
        target = Path(self._tmp.name) / "out.csv"
        original = d.filedialog.asksaveasfilename
        d.filedialog.asksaveasfilename = lambda **_kwargs: str(target)
        try:
            self.app.export_csv()
        finally:
            d.filedialog.asksaveasfilename = original
        self.assertTrue(target.exists())
        content = target.read_text(encoding="utf-8-sig")
        self.assertEqual(len(content.strip().splitlines()), 4)


class _RangeHandler(http.server.BaseHTTPRequestHandler):
    payload = b""
    ranges = []
    honour_range = True

    def do_GET(self):  # noqa: N802 - http.server API
        header = self.headers.get("Range")
        type(self).ranges.append(header)
        start = 0
        if header and header.startswith("bytes=") and self.honour_range:
            start = int(header.split("=", 1)[1].split("-")[0])
        body = type(self).payload[start:]
        self.send_response(206 if start else 200)
        self.send_header("Content-Length", str(len(body)))
        if start:
            total = len(type(self).payload)
            self.send_header(
                "Content-Range", f"bytes {start}-{total - 1}/{total}"
            )
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_args):
        pass


class TestHttpResume(unittest.TestCase):
    payload = bytes(range(256)) * 32  # 8192 bytes

    def _serve(self, honour_range):
        handler = type("Handler", (_RangeHandler,), {
            "payload": self.payload,
            "ranges": [],
            "honour_range": honour_range,
        })
        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        port = server.server_address[1]
        return f"http://127.0.0.1:{port}/video.mp4", handler

    def test_resume_uses_range_and_keeps_the_partial_file(self):
        url, handler = self._serve(honour_range=True)
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / "video.mp4.part"
            path.write_bytes(self.payload[:1000])
            client = d.HttpClient(timeout=5)
            client.stream_to_file(url, str(path))
            self.assertEqual(path.read_bytes(), self.payload)
            self.assertEqual(handler.ranges[-1], "bytes=1000-")

    def test_server_without_range_support_restarts_cleanly(self):
        url, _handler = self._serve(honour_range=False)
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / "video.mp4.part"
            path.write_bytes(self.payload[:1000])
            client = d.HttpClient(timeout=5)
            client.stream_to_file(url, str(path))
            self.assertEqual(path.read_bytes(), self.payload)

    def test_resume_disabled_sends_no_range(self):
        url, handler = self._serve(honour_range=True)
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / "video.mp4.part"
            path.write_bytes(self.payload[:1000])
            client = d.HttpClient(timeout=5)
            client.resume = False
            client.stream_to_file(url, str(path))
            self.assertIsNone(handler.ranges[-1])
            self.assertEqual(path.read_bytes(), self.payload)


@unittest.skipUnless(d.find_ffmpeg(), "ffmpeg not installed")
class TestAudioOnly(unittest.TestCase):
    def _make_video(self, folder: Path) -> Path:
        source = folder / "source.mp4"
        command = [
            d.find_ffmpeg(), "-y", "-v", "error",
            "-f", "lavfi", "-i", "sine=frequency=440:duration=0.4",
            "-f", "lavfi", "-i", "color=c=black:s=32x32:d=0.4",
            "-shortest", "-c:v", "libx264", "-preset", "ultrafast",
            "-c:a", "aac", str(source),
        ]
        done = subprocess.run(
            command, capture_output=True, text=True, timeout=120
        )
        if done.returncode != 0 or not source.exists():
            self.skipTest("ffmpeg cannot encode a test clip here")
        return source

    def test_extract_audio_returns_m4a_and_post_process_drops_video(self):
        with tempfile.TemporaryDirectory() as td:
            folder = Path(td)
            store = d.Store(folder / "app")
            client = SharedClient({"calls": [], "threads": []})
            source = self._make_video(folder)
            downloader = d.Downloader(folder, store, client, audio_only=True)
            audio = downloader._extract_audio(source)
            self.assertIsNotNone(audio)
            self.assertTrue(audio.exists())
            self.assertGreater(audio.stat().st_size, 1024)
            video = d.VideoMeta(aweme_id="1", desc="t", create_time=0)
            final = downloader._post_process(video, source)
            self.assertEqual(final, audio)
            self.assertFalse(source.exists())

if __name__ == "__main__":
    unittest.main()
