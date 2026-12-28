package android.graphics;
public class BitmapFactory { public static Bitmap decodeByteArray(byte[] b, int o, int n) { return Bitmap.createBitmap(b.length == 0 ? 1 : 144, 144, Bitmap.Config.ARGB_8888); } }
