package com.meikou.live

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pedro.encoder.input.gl.render.filters.NoFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
import com.pedro.library.view.GlStreamInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * 省電修改（scripts/rootencoder-patches）在真的 Android 上的檢查：
 * 每格畫面的濾鏡與圖層只畫一次、預覽和輸出都看得到圖層、暫停預覽時輸出照常。
 */
@RunWith(AndroidJUnit4::class)
class FilterDrawDeviceTest {
  private class CountingFilter : NoFilterRender() {
    val draws = AtomicInteger()
    override fun drawFilter() { draws.incrementAndGet(); super.drawFilter() }
  }

  /** 收畫面的一端（代替編碼器或螢幕）：數格數、記住正中間的顏色 */
  private class Sink(w: Int, h: Int, handler: Handler) {
    val frames = AtomicInteger()
    @Volatile var center = 0
    @Volatile var error: String? = null
    // RootEncoder 的 EGL 設定沒有要求透明度，模擬器給的是 RGBX
    val reader: ImageReader = ImageReader.newInstance(w, h, PixelFormat.RGBX_8888, 3).apply {
      setOnImageAvailableListener({ r ->
        try {
          r.acquireNextImage()?.use { img ->
            val p = img.planes[0]
            val at = h / 2 * p.rowStride + w / 2 * p.pixelStride
            center = Color.rgb(p.buffer.get(at).toInt() and 255, p.buffer.get(at + 1).toInt() and 255, p.buffer.get(at + 2).toInt() and 255)
            frames.incrementAndGet()
          }
        } catch (e: UnsupportedOperationException) { error = e.message }
      }, handler)
    }
  }

  @Test
  fun filtersAreDrawnOncePerFrameAndPreviewCanPause() {
    val w = 640; val h = 360
    val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    val thread = HandlerThread("sink").apply { start() }
    val handler = Handler(thread.looper)
    val encoder = Sink(w, h, handler)
    val preview = Sink(w, h, handler)
    val gl = GlStreamInterface(ctx)
    gl.setEncoderSize(w, h)
    gl.start()
    waitUntil("GL 啟動") { gl.isRunning() }
    gl.setPreviewResolution(w, h)
    gl.attachPreview(preview.reader.surface)
    gl.addMediaCodecSurface(encoder.reader.surface)
    val counter = CountingFilter()
    gl.addFilter(counter)
    gl.addFilter(ImageObjectFilterRender().apply {
      setImage(Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) })
      setScale(100f, 100f); setPosition(0f, 0f)
    })
    gl.surfaceTexture.setDefaultBufferSize(w, h)
    val camera = Surface(gl.surfaceTexture)
    fun shoot(n: Int) = repeat(n) {
      val c = camera.lockCanvas(null)
      c.drawColor(Color.RED)
      camera.unlockCanvasAndPost(c)
      Thread.sleep(60)
    }
    try {
      shoot(10) // 濾鏡一格只會加一個，先跑幾格
      Thread.sleep(300)
      val d0 = counter.draws.get(); val e0 = encoder.frames.get(); val p0 = preview.frames.get()
      shoot(30)
      Thread.sleep(500)
      val draws = counter.draws.get() - d0
      val out = encoder.frames.get() - e0
      val shown = preview.frames.get() - p0
      println("FilterDraw: draws=$draws encoder=$out preview=$shown")
      assertEquals(null, encoder.error); assertEquals(null, preview.error)
      assertTrue("輸出 $out 格", out in 20..30)
      assertEquals("預覽和輸出格數一樣", out, shown)
      assertEquals("每格只畫一次濾鏡（原本的 RootEncoder 會畫兩次）", out, draws)
      assertEquals("輸出看得到圖層", Color.BLUE, encoder.center)
      assertEquals("預覽看得到圖層", Color.BLUE, preview.center)

      // 螢幕變暗：預覽停住，輸出照常
      gl.setPreviewEnabled(false)
      Thread.sleep(200)
      val e1 = encoder.frames.get(); val p1 = preview.frames.get()
      shoot(20)
      Thread.sleep(300)
      assertEquals("預覽停止", p1, preview.frames.get())
      assertTrue("輸出照常", encoder.frames.get() - e1 >= 13)
      // 只剩預覽（還沒開播）也要看得到圖層
      gl.removeMediaCodecSurface()
      gl.setPreviewEnabled(true)
      preview.center = 0
      shoot(5)
      Thread.sleep(300)
      assertTrue("預覽恢復", preview.frames.get() > p1)
      assertEquals("沒開播時預覽看得到圖層", Color.BLUE, preview.center)
    } finally {
      camera.release(); gl.stop()
      encoder.reader.close(); preview.reader.close(); thread.quitSafely()
    }
  }

  private fun waitUntil(what: String, ok: () -> Boolean) {
    val end = System.currentTimeMillis() + 5000
    while (!ok()) { assertTrue("等不到：$what", System.currentTimeMillis() < end); Thread.sleep(20) }
  }
}
