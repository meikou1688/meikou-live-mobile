package android.media
class MediaCodec { class BufferInfo { @JvmField var offset = 0; @JvmField var size = 0; @JvmField var presentationTimeUs = 0L; @JvmField var flags = 0
  fun set(o: Int, s: Int, p: Long, f: Int) { offset = o; size = s; presentationTimeUs = p; flags = f } }
  companion object { const val BUFFER_FLAG_KEY_FRAME = 1; const val BUFFER_FLAG_SYNC_FRAME = 1; const val BUFFER_FLAG_CODEC_CONFIG = 2; const val BUFFER_FLAG_END_OF_STREAM = 4 } }
class MediaFormat { fun getInteger(n: String): Int = 0; fun getLong(n: String): Long = 0; fun containsKey(n: String) = false }
