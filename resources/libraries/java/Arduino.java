class Arduino {
    private static final long START = System.nanoTime();
    static final int HIGH = 1;
    static final int LOW = 0;
    static final int INPUT = 0;
    static final int OUTPUT = 1;
    static final int INPUT_PULLUP = 2;
    static final int LED_BUILTIN = 13;
    static final int A0 = 14;
    static final int A1 = 15;
    static final int A2 = 16;
    static final int A3 = 17;
    static final int A4 = 18;
    static final int A5 = 19;

    static void pinMode(int pin, int mode) {}
    static void digitalWrite(int pin, int value) {}
    static void analogWrite(int pin, int value) {}
    static void delay(int milliseconds) { try { Thread.sleep(milliseconds); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
    static void serialBegin(int baud) {}
    static int digitalRead(int pin) { return 0; }
    static int analogRead(int pin) { return 0; }
    static int millis() { return (int) ((System.nanoTime() - START) / 1000000); }
}
