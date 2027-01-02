public final class System {
    public static final PrintStream out = null;
    public static final PrintStream err = null;
}

class PrintStream {
    public native void print(Object x);
    public native void println();
    public native void println(Object x);
}
