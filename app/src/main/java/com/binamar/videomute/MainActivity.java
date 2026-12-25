package com.binamar.videomute;
import android.app.Activity;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.*;
import java.nio.ByteBuffer;

public class MainActivity extends Activity {
  private TextView status;
  private Button pick;
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    l.setGravity(Gravity.CENTER);
    l.setPadding(48, 48, 48, 48);
    pick = new Button(this);
    pick.setText("اختر فيديو لحذف الصوت");
    status = new TextView(this);
    status.setTextSize(18);
    status.setGravity(Gravity.CENTER);
    l.addView(pick);
    l.addView(status);
    setContentView(l);
    pick.setOnClickListener(v -> {
      Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
      i.addCategory(Intent.CATEGORY_OPENABLE);
      i.setType("video/*");
      startActivityForResult(i, 1);
    });
  }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (res != RESULT_OK || data == null) return;
    Uri in = data.getData();
    pick.setEnabled(false);
    status.setText("جارٍ التصدير...");
    new Thread(() -> {
      String msg;
      try { mute(in); msg = "تم! الفيديو في Movies/VideoMute"; }
      catch (Exception ex) { msg = "تعذّر التصدير: " + ex.getMessage(); }
      String m = msg;
      runOnUiThread(() -> { status.setText(m); pick.setEnabled(true); });
    }).start();
  }
  private void mute(Uri in) throws Exception {
    MediaExtractor ex = new MediaExtractor();
    ex.setDataSource(this, in, null);
    MediaFormat f = null;
    for (int i = 0; i < ex.getTrackCount(); i++) {
      MediaFormat t = ex.getTrackFormat(i);
      if (t.getString(MediaFormat.KEY_MIME).startsWith("video/")) { f = t; ex.selectTrack(i); break; }
    }
    if (f == null) throw new Exception("لا يوجد مسار فيديو");
    String mime = f.getString(MediaFormat.KEY_MIME);
    boolean webm = mime.contains("vp8") || mime.contains("vp9") || mime.contains("x-vnd.on2");
    ContentValues cv = new ContentValues();
    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "muted_" + System.currentTimeMillis() + (webm ? ".webm" : ".mp4"));
    cv.put(MediaStore.MediaColumns.MIME_TYPE, webm ? "video/webm" : "video/mp4");
    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/VideoMute");
    cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
    ContentResolver cr = getContentResolver();
    Uri out = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
    boolean ok = false;
    try (ParcelFileDescriptor fd = cr.openFileDescriptor(out, "rw")) {
      MediaMuxer mx = new MediaMuxer(fd.getFileDescriptor(), webm ? MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM : MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      try {
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        mr.setDataSource(this, in);
        String rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
        mr.release();
        if (rot != null) mx.setOrientationHint(Integer.parseInt(rot));
        int track = mx.addTrack(f);
        mx.start();
        int size = f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE) ? f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) : 0;
        ByteBuffer buf = ByteBuffer.allocate(Math.max(size, 16 * 1024 * 1024));
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int n;
        while ((n = ex.readSampleData(buf, 0)) >= 0) {
          int flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
          info.set(0, n, ex.getSampleTime(), flags);
          mx.writeSampleData(track, buf, info);
          ex.advance();
        }
        mx.stop();
        ok = true;
      } finally { mx.release(); }
    } finally {
      ex.release();
      if (ok) { ContentValues done = new ContentValues(); done.put(MediaStore.MediaColumns.IS_PENDING, 0); cr.update(out, done, null, null); }
      else cr.delete(out, null, null);
    }
  }
}
