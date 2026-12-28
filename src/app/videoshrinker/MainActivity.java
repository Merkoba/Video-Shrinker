package app.videoshrinker;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.WindowManager;
import android.webkit.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Shows the bundled page and runs FFmpeg for it. Results go to the Video shrinker album. */
public class MainActivity extends Activity {
  static final String HOST = "app.local";
  WebView web;
  final List<Uri> videos = Collections.synchronizedList(new ArrayList<>());
  final ExecutorService worker = Executors.newSingleThreadExecutor();
  volatile boolean busy, ready, cancelled;
  volatile java.lang.Process process;
  int sent = 0;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    if (state == null) receive(getIntent());
    start();
  }

  void start() {
    web = new WebView(this);
    web.setBackgroundColor(getColor(R.color.brand));
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    s.setMediaPlaybackRequiresUserGesture(false);
    web.addJavascriptInterface(new Bridge(), "Native");
    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        return serve(r.getUrl());
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        return !HOST.equals(r.getUrl().getHost());
      }
      @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
        v.destroy();
        stop();
        setBusy(false);
        ready = false;
        sent = 0;
        android.widget.Toast.makeText(MainActivity.this, "The phone ran out of memory. Your videos are still in the list.", android.widget.Toast.LENGTH_LONG).show();
        start();
        return true;
      }
    });
    setContentView(web);
    web.loadUrl("https://" + HOST + "/index.html");
  }

  WebResourceResponse serve(Uri u) {
    try {
      if (!HOST.equals(u.getHost())) throw new FileNotFoundException();
      String p = u.getPath().substring(1);
      String type = p.endsWith(".html") ? "text/html" : p.endsWith(".js") ? "text/javascript"
          : p.endsWith(".css") ? "text/css" : p.endsWith(".woff2") ? "font/woff2" : "application/octet-stream";
      return new WebResourceResponse(type, type.startsWith("text") ? "utf-8" : null, getAssets().open(p));
    } catch (Exception e) {
      return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
    }
  }

  void receive(Intent i) {
    if (i == null || i.getAction() == null) return;
    if (i.getAction().equals(Intent.ACTION_SEND)) add(i.getParcelableExtra(Intent.EXTRA_STREAM));
    if (i.getAction().equals(Intent.ACTION_SEND_MULTIPLE)) {
      ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
      if (l != null) for (Uri u : l) add(u);
    }
  }

  // Only content:// links from other apps, never file paths
  void add(Uri u) { if (u != null && "content".equals(u.getScheme())) videos.add(u); }

  @Override protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    receive(i);
    announce();
  }

  @Override protected void onActivityResult(int code, int result, Intent d) {
    super.onActivityResult(code, result, d);
    if (code != 1 || result != RESULT_OK || d == null) return;
    ClipData c = d.getClipData();
    if (c != null) for (int k = 0; k < c.getItemCount(); k++) add(c.getItemAt(k).getUri());
    else add(d.getData());
    announce();
  }

  void tell(JSONObject m) { runOnUiThread(() -> web.evaluateJavascript("onNative(" + m + ")", null)); }

  void tell(int id, String type, Object... kv) {
    try {
      JSONObject m = new JSONObject().put("id", id).put("type", type);
      for (int k = 0; k < kv.length; k += 2) m.put((String) kv[k], kv[k + 1]);
      tell(m);
    } catch (JSONException e) { throw new RuntimeException(e); }
  }

  /** Describes newly added videos to the page */
  void announce() {
    if (!ready) return;
    new Thread(() -> {
      synchronized (videos) {
        try {
          JSONArray a = new JSONArray();
          for (; sent < videos.size(); sent++) a.put(describe(sent));
          if (a.length() > 0) tell(new JSONObject().put("type", "added").put("videos", a));
        } catch (JSONException e) { throw new RuntimeException(e); }
      }
    }).start();
  }

  JSONObject describe(int id) throws JSONException {
    Uri u = videos.get(id);
    String name = "video.mp4";
    long size = 0, dur = 0;
    int w = 0, h = 0;
    boolean hdr = false;
    try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
      if (c != null && c.moveToFirst()) {
        if (c.getString(0) != null) name = c.getString(0);
        size = c.getLong(1);
      }
    } catch (Exception e) { /* keep the defaults */ }
    MediaMetadataRetriever r = new MediaMetadataRetriever();
    try {
      r.setDataSource(this, u);
      dur = num(r, MediaMetadataRetriever.METADATA_KEY_DURATION);
      w = (int) num(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
      h = (int) num(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
      if (num(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0) { int t = w; w = h; h = t; }
      if (Build.VERSION.SDK_INT >= 30) {
        long t = num(r, MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER);
        hdr = t == 6 || t == 7; // PQ or HLG
      }
    } catch (Exception e) { /* FFmpeg may still read it */ }
    finally { try { r.release(); } catch (Exception e) { /* nothing to free */ } }
    return new JSONObject().put("id", id).put("name", name).put("size", size).put("dur", dur).put("w", w).put("h", h).put("hdr", hdr);
  }

  static long num(MediaMetadataRetriever r, int key) {
    String s = r.extractMetadata(key);
    try { return s == null ? 0 : Long.parseLong(s); } catch (NumberFormatException e) { return 0; }
  }

  void shrink(int id, int crf, int res, boolean mute) {
    File in = new File(getCacheDir(), "in"), out = new File(getCacheDir(), "out.mp4");
    try {
      JSONObject v = describe(id);
      if (getCacheDir().getUsableSpace() < v.getLong("size") * 2 + 100_000_000L) {
        tell(id, "failed", "text", "There isn't enough free space on this phone. Free some up, then try again.");
        return;
      }
      try (InputStream i = getContentResolver().openInputStream(videos.get(id)); OutputStream o = new FileOutputStream(in)) { copy(i, o); }
      boolean hdr = v.getBoolean("hdr");
      int code = cancelled ? 1 : ffmpeg(id, in, out, crf, res, mute, hdr, v.getLong("dur"));
      if (code != 0 && hdr && !cancelled) code = ffmpeg(id, in, out, crf, res, mute, false, v.getLong("dur"));
      if (cancelled) { tell(id, "cancelled"); return; }
      if (code != 0 || out.length() == 0) {
        tell(id, "failed", "text", "This video couldn't be converted. " + lastLine);
        return;
      }
      String name = v.getString("name").replaceAll("\\.[^.]*$", "") + "-crf" + crf + (res > 0 ? "-" + res + "p" : "") + (mute ? "-muted" : "") + ".mp4";
      Uri saved = save(out, name);
      tell(id, "done", "link", saved.toString(), "size", out.length());
    } catch (Exception e) {
      if (cancelled) tell(id, "cancelled");
      else tell(id, "failed", "text", "This video couldn't be converted. " + e.getMessage());
    } finally { in.delete(); out.delete(); }
  }

  String lastLine = "";

  int ffmpeg(int id, File in, File out, int crf, int res, boolean mute, boolean hdr, long durMs) throws Exception {
    // res caps the short side, so upright videos work the same way as wide ones
    String scale = res > 0
        ? "scale=w='if(gt(iw,ih),-2,trunc(min(" + res + ",iw)/2)*2)':h='if(gt(iw,ih),trunc(min(" + res + ",ih)/2)*2,-2)'"
        : "scale=w='trunc(iw/2)*2':h='trunc(ih/2)*2'";
    if (hdr) scale += ":out_color_matrix=bt709:out_primaries=bt709:out_transfer=bt709:out_range=tv";
    List<String> c = new ArrayList<>(Arrays.asList(getApplicationInfo().nativeLibraryDir + "/libffmpeg.so",
        "-y", "-hide_banner", "-nostdin", "-loglevel", "error", "-nostats", "-progress", "pipe:1",
        "-i", in.getPath(), "-map", "0:v:0"));
    if (mute) c.add("-an");
    else c.addAll(Arrays.asList("-map", "0:a:0?", "-c:a", "aac", "-b:a", "128k"));
    c.addAll(Arrays.asList("-vf", scale + ",format=yuv420p", "-c:v", "libx264", "-preset", "veryfast", "-crf", "" + crf,
        "-map_metadata", "-1", "-movflags", "+faststart", out.getPath()));
    lastLine = "";
    process = new ProcessBuilder(c).redirectErrorStream(true).start();
    if (cancelled) process.destroy();
    long shown = 0;
    try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
      for (String l; (l = r.readLine()) != null;) {
        if (l.startsWith("out_time_us=")) {
          long now = SystemClock.elapsedRealtime();
          if (durMs > 0 && now - shown > 400) {
            shown = now;
            try { tell(id, "progress", "f", Math.max(0, Math.min(1, Long.parseLong(l.substring(12)) / 1000.0 / durMs))); }
            catch (NumberFormatException e) { /* N/A before the first frame */ }
          }
        } else if (!l.matches("[a-z0-9_]+=.*")) lastLine = l;
      }
    }
    int code = process.waitFor();
    process = null;
    return code;
  }

  Uri save(File f, String name) throws IOException {
    ContentValues v = new ContentValues();
    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
    v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
    v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Video shrinker");
    v.put(MediaStore.MediaColumns.IS_PENDING, 1);
    Uri u = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
    if (u == null) throw new IOException("It couldn't be saved to the gallery.");
    try (InputStream i = new FileInputStream(f); OutputStream o = getContentResolver().openOutputStream(u)) { copy(i, o); }
    catch (IOException e) { getContentResolver().delete(u, null, null); throw e; }
    v.clear();
    v.put(MediaStore.MediaColumns.IS_PENDING, 0);
    getContentResolver().update(u, v, null, null);
    return u;
  }

  void copy(InputStream i, OutputStream o) throws IOException {
    byte[] b = new byte[1 << 20];
    for (int n; (n = i.read(b)) > 0;) {
      if (cancelled) throw new IOException("Cancelled");
      o.write(b, 0, n);
    }
  }

  @Override public void onBackPressed() {
    if (busy) moveTaskToBack(true); else super.onBackPressed();
  }

  @Override protected void onDestroy() { stop(); worker.shutdown(); web.destroy(); super.onDestroy(); }

  void stop() {
    cancelled = true;
    java.lang.Process p = process;
    if (p != null) p.destroy();
  }

  void setBusy(boolean b) {
    busy = b;
    if (b) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  }

  class Bridge {
    @JavascriptInterface public void ready() { ready = true; announce(); }

    @JavascriptInterface public void busy(boolean b) { runOnUiThread(() -> setBusy(b)); }

    @JavascriptInterface public void pick() {
      Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("video/*")
          .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
      runOnUiThread(() -> startActivityForResult(i, 1));
    }

    @JavascriptInterface public void start(int id, int crf, int res, boolean mute) {
      cancelled = false;
      worker.execute(() -> shrink(id, crf, res, mute));
    }

    @JavascriptInterface public void cancel() { stop(); }

    @JavascriptInterface public boolean remove(String link) {
      try { return ours(link) && getContentResolver().delete(Uri.parse(link), null, null) > 0; }
      catch (Exception e) { return false; }
    }

    @JavascriptInterface public void view(String link) {
      if (ours(link)) launch(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(link), "video/mp4"));
    }

    @JavascriptInterface public void share(String link) {
      if (!ours(link)) return;
      Intent i = new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(link));
      i.setClipData(ClipData.newRawUri("", Uri.parse(link)));
      launch(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null));
    }

    boolean ours(String link) { return MediaStore.AUTHORITY.equals(Uri.parse(link).getAuthority()); }

    void launch(Intent i) {
      i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      runOnUiThread(() -> { try { startActivity(i); } catch (ActivityNotFoundException e) { /* no app can open it */ } });
    }
  }
}
