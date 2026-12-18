package android.util;

/**
 * ⚠️ 仅存在于 unit test 源集（app/src/test）——遮蔽 mockable android.jar 里的
 * android.util.Pair。
 *
 * 背景（2026-10-27 ExifCaptureWriteTest）：JVM 单测的 mockable android.jar 会把
 * 所有方法体替换为默认值实现，android.util.Pair 的**构造器被掏空**，字段
 * first/second 永远是 null。androidx ExifInterface.setAttribute 内部用
 * guessDataFormat 返回 Pair 再解引用 first，于是必然
 * "Cannot invoke Integer.intValue() because guess.first is null"。
 * 本类提供真实构造行为，test classes 在类路径上先于 mockable jar，自然生效。
 *
 * 与 AOSP android.util.Pair 的公有签名保持一致，不要往里加任何逻辑。
 */
public class Pair<F, S> {
    public final F first;
    public final S second;

    public Pair(F first, S second) {
        this.first = first;
        this.second = second;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Pair)) return false;
        Pair<?, ?> p = (Pair<?, ?>) o;
        return first == null ? p.first == null : first.equals(p.first)
            && (second == null ? p.second == null : second.equals(p.second));
    }

    @Override
    public int hashCode() {
        int h1 = first == null ? 0 : first.hashCode();
        int h2 = second == null ? 0 : second.hashCode();
        return h1 ^ (h2 * 31);
    }

    @Override
    public String toString() {
        return "Pair{" + String.valueOf(first) + " " + String.valueOf(second) + "}";
    }

    public static <A, B> Pair<A, B> create(A a, B b) {
        return new Pair<>(a, b);
    }
}
