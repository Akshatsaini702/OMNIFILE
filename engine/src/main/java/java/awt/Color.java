package java.awt;

/**
 * The few parts of desktop Java's Color that Apache POI's old-Excel code touches.
 * Android has no java.awt, and POI's built-in palette can't load without this class.
 */
public class Color implements java.io.Serializable {
    private static final long serialVersionUID = 1L;
    public static final Color BLACK = new Color(0, 0, 0);
    public static final Color WHITE = new Color(255, 255, 255);
    private final int value;
    public Color(int rgb) { value = 0xff000000 | rgb; }
    public Color(int rgba, boolean hasAlpha) { value = hasAlpha ? rgba : 0xff000000 | rgba; }
    public Color(int r, int g, int b) { this(r, g, b, 255); }
    public Color(int r, int g, int b, int a) { value = (a & 255) << 24 | (r & 255) << 16 | (g & 255) << 8 | (b & 255); }
    public int getRed() { return value >> 16 & 255; }
    public int getGreen() { return value >> 8 & 255; }
    public int getBlue() { return value & 255; }
    public int getAlpha() { return value >>> 24; }
    public int getRGB() { return value; }
    @Override public int hashCode() { return value; }
    @Override public boolean equals(Object o) { return o instanceof Color && ((Color) o).value == value; }
}
