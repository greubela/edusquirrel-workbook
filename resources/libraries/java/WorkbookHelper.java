class WorkbookHelper {
    private static final java.util.Scanner scanner = new java.util.Scanner(System.in);

    /** Prints the prompt and reads one line of input. */
    static String readLine(String prompt) {
        System.out.print(prompt);
        return scanner.nextLine();
    }

    /** A random whole number from start to end, both included. */
    static int randomBetween(int start, int end) {
        if (start > end) throw new IllegalArgumentException("The random interval must not be empty.");
        return (int) java.util.concurrent.ThreadLocalRandom.current().nextLong(start, (long) end + 1);
    }

    /** The parts of a text between the separators. */
    static java.util.List<String> split(String text, String separator) {
        if (separator.isEmpty()) throw new IllegalArgumentException("The separator must not be empty.");
        return new java.util.ArrayList<>(java.util.Arrays.asList(text.split(java.util.regex.Pattern.quote(separator), -1)));
    }

    /** Whether a text is not empty and holds only letters. */
    static boolean isLetters(String text) {
        for (String character : characters(text)) {
            if (!Character.isLetter(character.codePointAt(0))) return false;
        }
        return !text.isEmpty();
    }

    /** The characters of a text, one by one. */
    static java.util.List<String> characters(String text) {
        java.util.List<String> characters = new java.util.ArrayList<>();
        for (int i = 0; i < text.length(); i += Character.charCount(text.codePointAt(i))) {
            characters.add(Character.toString(text.codePointAt(i)));
        }
        return characters;
    }

    /** A table whose rows can be changed on their own. */
    static <T> java.util.List<java.util.List<T>> table(int rows, int columns, T value) {
        java.util.List<java.util.List<T>> table = new java.util.ArrayList<>();
        for (int row = 0; row < rows; row++) {
            table.add(new java.util.ArrayList<>(java.util.Collections.nCopies(columns, value)));
        }
        return table;
    }
}
