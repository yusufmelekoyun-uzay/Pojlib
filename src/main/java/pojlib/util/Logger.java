package pojlib.util;

import androidx.annotation.Keep;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.ref.WeakReference;
import java.util.regex.Pattern;

/** Singleton class made to log on one file
 * The singleton part can be removed but will require more implementation from the end-dev
 */
@Keep
public class Logger {

    /* Instance variables */
    // latestlog.txt is what the launcher shows: only the loading progress, hang/loop warnings and errors.
    // Everything else goes to latestlog-completo.txt, for debugging.
    private final File mLogFile;
    private final File mFullLogFile;
    private PrintStream mLogStream;
    private PrintStream mFullStream;
    private WeakReference<eventLogListener> mLogListenerWeakReference = null;

    /* No public construction */
    private Logger(){
        this("latestlog.txt");
    }

    private Logger(String fileName){
        mLogFile = new File(Constants.USER_HOME, fileName);
        mFullLogFile = new File(Constants.USER_HOME, fileName.replace(".txt", "-completo.txt"));
        openFiles();
    }

    private void openFiles() {
        // QuestCraft: when the game crashes natively the whole app closes and the log screen goes with it.
        // Keep the previous run's full log as latestlog-onceki.txt and show its last lines on the next start.
        java.util.List<String> previousTail = null;
        java.util.List<String> previousProblems = null;
        if (mFullLogFile.isFile() && mFullLogFile.length() > 0) {
            File previous = new File(mFullLogFile.getParentFile(), "latestlog-onceki.txt");
            previous.delete();
            if (mFullLogFile.renameTo(previous)) {
                previousTail = readTail(previous, 30);
                previousProblems = readProblems(previous, 25);
            }
        }
        try {
            mLogFile.delete();
            mLogFile.createNewFile();
            mLogStream = new PrintStream(mLogFile.getAbsolutePath());
            mFullLogFile.delete();
            mFullLogFile.createNewFile();
            mFullStream = new PrintStream(mFullLogFile.getAbsolutePath());
        } catch (IOException e) {
            e.printStackTrace();
        }
        if (previousProblems != null && !previousProblems.isEmpty() && mLogStream != null) {
            writeBoth("<b>" + color(YELLOW, "--- ONCEKI CALISMADAKI HATA/UYARI SATIRLARI ---") + "</b>");
            for (String line : previousProblems) {
                if (line.length() > 200) {
                    line = line.substring(0, 200) + "...";
                }
                writeBoth(color(RED, line.replaceAll("</?(b|noparse|color[^>]*)>", "")));
            }
        }
        if (previousTail != null && mLogStream != null) {
            writeBoth("<b>" + color(YELLOW, "--- ONCEKI CALISMANIN SON SATIRLARI (latestlog-onceki.txt) ---") + "</b>");
            for (String line : previousTail) {
                if (line.length() > 200) {
                    line = line.substring(0, 200) + "...";
                }
                // strip the color tags the previous run wrote itself
                line = line.replaceAll("</?(b|noparse|color[^>]*)>", "");
                writeBoth(color(DARK_RED, line));
            }
            writeBoth("<b>" + color(YELLOW, "--- ONCEKI CALISMA SONU ---") + "</b>");
        }
        if (mLogStream != null) {
            showNewestCrashReport();
        }
        mProgress = 0;
        mErrorShown = false;
        mRecentErrors.clear();
    }

    /**
     * QuestCraft: shows the start of the newest Minecraft crash report (description, exception, first stack
     * frames) once, so it can be read in the headset without a file manager.
     */
    private void showNewestCrashReport() {
        File instances = new File(Constants.USER_HOME, "instances");
        File[] dirs = instances.listFiles();
        if (dirs == null) {
            return;
        }
        File newest = null;
        for (File dir : dirs) {
            File[] reports = new File(dir, "crash-reports").listFiles((d, name) -> name.endsWith(".txt"));
            if (reports == null) {
                continue;
            }
            for (File report : reports) {
                if (newest == null || report.lastModified() > newest.lastModified()) {
                    newest = report;
                }
            }
        }
        if (newest == null) {
            return;
        }
        File shown = new File(Constants.USER_HOME, "crash-report-gosterildi.txt");
        try {
            if (shown.isFile() && FileUtil.read(shown.getPath()).trim().equals(newest.getName())) {
                return;
            }
        } catch (IOException ignored) {
        }

        java.util.List<String> lines = new java.util.ArrayList<>();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(newest))) {
            String line;
            boolean started = false;
            int frames = 0;
            while ((line = reader.readLine()) != null && lines.size() < 40) {
                if (!started) {
                    started = line.startsWith("Description:");
                    if (!started) {
                        continue;
                    }
                }
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (line.trim().startsWith("at ")) {
                    if (++frames > 14) {
                        continue;
                    }
                } else if (line.startsWith("A detailed walkthrough")) {
                    break;
                }
                lines.add(line.length() > 200 ? line.substring(0, 200) + "..." : line);
            }
        } catch (IOException e) {
            return;
        }
        writeBoth("<b>" + color(YELLOW, "--- SON COKME RAPORU: " + newest.getParentFile().getParentFile().getName()
            + "/" + newest.getName() + " ---") + "</b>");
        for (String line : lines) {
            writeBoth(color(RED, line));
        }
        writeBoth("<b>" + color(YELLOW, "--- COKME RAPORU SONU ---") + "</b>");
        try {
            FileUtil.write(shown.getPath(), newest.getName().getBytes());
        } catch (IOException ignored) {
        }
    }

    // last `count` warning/error lines of a log, skipping stack frames and repeats
    private static java.util.List<String> readProblems(File file, int count) {
        Pattern problem = Pattern.compile("(?i)(/WARN\\]|/ERROR\\]|exception|error|failed|XR_ERROR|GL_INVALID|unsupported|not supported)");
        java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
        String last = null;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.startsWith("at ") || trimmed.startsWith("...") || !problem.matcher(line).find()) {
                    continue;
                }
                String key = trimmed.replaceAll("^\\[[0-9:]+\\] ", "");
                if (key.equals(last)) {
                    continue;
                }
                last = key;
                lines.addLast(line);
                if (lines.size() > count) {
                    lines.removeFirst();
                }
            }
        } catch (IOException e) {
            return null;
        }
        return new java.util.ArrayList<>(lines);
    }

    private static java.util.List<String> readTail(File file, int count) {
        java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<>();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                tail.addLast(line);
                if (tail.size() > count) {
                    tail.removeFirst();
                }
            }
        } catch (IOException e) {
            return null;
        }
        return new java.util.ArrayList<>(tail);
    }

    private static final class SLoggerSingletonHolder {
        static final Logger sLoggerSingleton = new Logger();
    }

    public static Logger getInstance(){
        return SLoggerSingletonHolder.sLoggerSingleton;
    }


    /** Print the text to the log file if not censored */
    public void appendToLog(String text){
        if(shouldCensorLog(text)) return;
        appendToLogUnchecked(text);
    }

    /** Print the text to the log file, no china censoring there */
    public synchronized void appendToLogUnchecked(String text){
        // The native stdout bridge hands over chunks that may hold several lines
        for (String line : text.split("\n")) {
            writeLine(line);
        }
        notifyLogListener(text);
    }

    // ---- Colors for the launcher's log view (a TextMeshPro text, which renders rich text tags) ----

    private static final String RED = "#FF5555", DARK_RED = "#D07070", YELLOW = "#FFD54F", GREEN = "#7CD67C",
            GRAY = "#8C8C8C", CYAN = "#4DD0E1", MAGENTA = "#E57CE5";
    private static final Pattern KNOWN = Pattern.compile(
            "incompatible JNA native library|oshi\\.|SystemReport|Failed retrieving info for group|JNA|jna\\.|offending library|jnidispatch|^Expected: \\d|^Found:\\s+\\d|- remove or uninstall|- set the system property jna|- set jna\\.boot|jnidispatch library included|To resolve this issue");
    private static final Pattern FATAL = Pattern.compile(
            "FATAL|Fatal signal|SIGSEGV|SIGSYS|SIGABRT|Exception in thread|Caused by|UnsatisfiedLinkError|NoClassDefFoundError|ExceptionInInitializerError|OutOfMemoryError|StackOverflowError|NoSuchMethodError|NoSuchFieldError|ClassNotFoundException|/ERROR\\]|Java Exit code: -?[1-9]|Failed to install|Unable to download|Crash Report|Exception:|Exception$|Error:|Error$|failed");
    private static final Pattern WARN = Pattern.compile("/WARN\\]|WARNING|Warning:");
    private static final Pattern GOOD = Pattern.compile(
            "Loading Minecraft|Loading \\d+ mods|Backend library|OpenGL|OpenXR initialized|VR connected|Sound engine started|Created: \\d+x\\d+|Reloading ResourceManager| installed$|Java Exit code: 0|Done processing args|Setting user|Downloading|downloaded$");
    private static final Pattern STACK = Pattern.compile("^\\s+at |^\\s+\\.\\.\\. \\d+ more");
    private static final Pattern GAME_OPENED = Pattern.compile("Sound engine started|OpenXR initialized|VR connected");

    private long mLastLogTime = System.currentTimeMillis();
    private String mLastLine = null;
    private int mRepeats = 0;
    private boolean mInRenderDump = false;
    private volatile boolean mGameOpened = false;

    private static String color(String hex, String text) {
        // noparse keeps things like <clinit> from being read as tags
        return "<color=" + hex + "><noparse>" + text + "</noparse></color>";
    }

    private void writeLine(String line) {
        mLastLogTime = System.currentTimeMillis();
        if (GAME_OPENED.matcher(line).find()) {
            mGameOpened = true;
        }

        // Collapse identical consecutive lines and flag a possible loop
        if (line.equals(mLastLine)) {
            mRepeats++;
            if (mRepeats == 50 && !mGameOpened) {
                writeBanner(RED, "POSSIVEL LOOP: a mesma linha se repetiu 50 vezes seguidas");
            }
            return;
        }
        if (mRepeats > 0) {
            mFullStream.println(color(MAGENTA, "    ^ linha acima repetida mais " + mRepeats + " vez(es)"));
        }
        mLastLine = line;
        mRepeats = 0;

        mFullStream.println(colorize(line));
        rememberError(line);
        updateProgress(line);
        showUserError(line);
    }

    // ---- Errors in the launcher view: only those that stop the game, with the lines that led to them ----

    private static final Pattern USER_ERROR = Pattern.compile(
            "Game crashed|Java Exit code: -?[1-9]|Crash report saved|Exception in thread \"(main|Render thread)\"|Fatal signal|SIGSEGV|SIGABRT|SIGSYS|OutOfMemoryError|Failed to install|Unable to download|Mods failed to download|Could not download");
    private final java.util.ArrayDeque<String> mRecentErrors = new java.util.ArrayDeque<>();
    private boolean mErrorShown = false;

    /** keeps the last few error lines (not the known harmless ones) to explain a crash */
    private void rememberError(String line) {
        if (KNOWN.matcher(line).find()) {
            return;
        }
        if (FATAL.matcher(line).find() || (STACK.matcher(line).find() && !mRecentErrors.isEmpty())) {
            mRecentErrors.addLast(line);
            while (mRecentErrors.size() > 12) {
                mRecentErrors.removeFirst();
            }
        }
    }

    private void showUserError(String line) {
        if (!USER_ERROR.matcher(line).find()) {
            return;
        }
        if (!mErrorShown) {
            mErrorShown = true;
            mLogStream.println();
            mLogStream.println("<b>" + color(RED, "ERRO: " + line) + "</b>");
            if (!mRecentErrors.isEmpty()) {
                mLogStream.println(color(GRAY, "Ultimas mensagens de erro antes disso:"));
                for (String e : mRecentErrors) {
                    mLogStream.println(color(DARK_RED, e));
                }
            }
            mLogStream.println(color(GRAY, "Log completo em latestlog-completo.txt"));
        } else {
            mLogStream.println(color(RED, line));
        }
        mLogStream.flush();
    }

    // ---- Startup progress, from the milestones that show up in the log ----

    private static final Object[][] MILESTONES = {
            {Pattern.compile("^Checking LWJGL"), 5, "Preparando LWJGL"},
            {Pattern.compile("^Checking JRE"), 10, "Verificando o Java"},
            {Pattern.compile("^Installing JRE"), 12, "Baixando o Java"},
            {Pattern.compile("^Checking Client"), 18, "Verificando o Minecraft"},
            {Pattern.compile("^Checking Libraries"), 24, "Verificando bibliotecas"},
            {Pattern.compile("^Checking assets"), 30, "Verificando assets"},
            {Pattern.compile("^Modifying Vivecraft config"), 34, "Configurando o Vivecraft"},
            {Pattern.compile("^QuestCraft: Setting JVM memory"), 38, "Iniciando o Java"},
            {Pattern.compile("Done processing args"), 42, "Java iniciado"},
            {Pattern.compile("Loading Minecraft .* with Fabric"), 48, "Minecraft carregando (Fabric)"},
            {Pattern.compile("Loading \\d+ mods"), 52, "Carregando mods"},
            {Pattern.compile("Vivecraft: applying"), 56, "Aplicando ajustes do Vivecraft"},
            {Pattern.compile("Setting user"), 62, "Conta conectada"},
            {Pattern.compile("Backend library"), 68, "Iniciando janela e OpenGL"},
            {Pattern.compile("Backend API|OpenGL|GL version"), 74, "OpenGL pronto"},
            {Pattern.compile("Reloading ResourceManager"), 82, "Carregando recursos"},
            {Pattern.compile("Created: \\d+x\\d+"), 90, "Montando texturas"},
            {Pattern.compile("Sound engine started|OpenXR initialized|VR connected"), 100, "Minecraft iniciado!"},
    };
    private static final Pattern PROGRESS_FAILED = Pattern.compile("Game crashed|Java Exit code: -?[1-9]|Crash report saved");
    private int mProgress = 0;

    private void updateProgress(String line) {
        // A new launch starts over
        if (((Pattern) MILESTONES[0][0]).matcher(line).find()) {
            mProgress = 0;
            mErrorShown = false;
            mRecentErrors.clear();
        }
        if (mProgress > 0 && mProgress < 100 && PROGRESS_FAILED.matcher(line).find()) {
            writeBoth("<b>" + color(RED, progressBar(mProgress) + " PAROU EM " + mProgress + "% (o jogo fechou com erro)") + "</b>");
            mProgress = 0;
            return;
        }
        for (Object[] m : MILESTONES) {
            int percent = (Integer) m[1];
            if (percent > mProgress && ((Pattern) m[0]).matcher(line).find()) {
                mProgress = percent;
                mStepName = (String) m[2];
                mStepSince = System.currentTimeMillis();
                String hex = percent == 100 ? GREEN : CYAN;
                writeBoth("<b>" + color(hex, progressBar(percent) + " " + percent + "% " + m[2]) + "</b>");
                return;
            }
        }
    }

    private String mStepName = "Iniciando";
    private long mStepSince = System.currentTimeMillis();

    /** the current loading step and how long it has been going, for "still loading" messages */
    public synchronized String describeStep() {
        long seconds = (System.currentTimeMillis() - mStepSince) / 1000;
        return mProgress + "% " + mStepName + " (" + seconds + "s nesta etapa)";
    }

    public int getProgress() {
        return mProgress;
    }

    private void writeBoth(String text) {
        mLogStream.println(text);
        mLogStream.flush();
        mFullStream.println(text);
    }

    private static String progressBar(int percent) {
        int filled = percent / 5;
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < 20; i++) {
            sb.append(i < filled ? '#' : '-');
        }
        return sb.append(']').toString();
    }

    private String colorize(String line) {
        if (line.contains("questcraft stack dump")) {
            mInRenderDump = false;
            return "<b>" + color(CYAN, ">>> DUMP DE THREADS (onde cada thread esta agora)") + "</b>";
        }
        if (line.startsWith("\"Render thread\"")) {
            mInRenderDump = true;
            return "<b>" + color(MAGENTA, ">>> Render thread (thread principal do jogo): " + line) + "</b>";
        }
        if (line.startsWith("\"")) {
            mInRenderDump = false;
        }
        boolean stackLine = STACK.matcher(line).find();
        if (mInRenderDump && stackLine) return color(MAGENTA, line);
        if (KNOWN.matcher(line).find()) return color(GRAY, line);
        if (stackLine) return color(DARK_RED, line);
        if (FATAL.matcher(line).find()) return "<b>" + color(RED, line) + "</b>";
        if (WARN.matcher(line).find()) return color(YELLOW, line);
        if (GOOD.matcher(line).find()) return color(GREEN, line);
        return "<noparse>" + line + "</noparse>";
    }

    /** A highlighted banner, e.g. for a detected loop or hang, shown in the launcher too */
    public synchronized void writeBanner(String hex, String text) {
        writeBoth("<b>" + color(hex, "==================== " + text + " ====================") + "</b>");
    }

    /** A status line from GameMonitor; does not count as game output, only in the full log */
    public synchronized void writeStatus(String text) {
        mFullStream.println(color(GRAY, "[monitor] " + text));
    }

    /** A short "still loading" line for the launcher view */
    public synchronized void writeUserStatus(String text) {
        writeBoth(color(GRAY, text));
    }

    public long getLastLogTime() {
        return mLastLogTime;
    }

    public boolean isGameOpened() {
        return mGameOpened;
    }

    public static final String BANNER_RED = RED;
    public static final String BANNER_YELLOW = YELLOW;

    /** Reset the log file, effectively erasing any previous logs */
    public synchronized void reset(){
        mLogStream.close();
        mFullStream.close();
        openFiles();
    }

    /** Disables the printing */
    public void shutdown(){
        mLogStream.close();
        mFullStream.close();
    }

    /**
     * Perform various checks to see if the log is safe to print
     * Subclasses may want to override this behavior
     * @param text The text to check
     * @return Whether the log should be censored
     */
    private static boolean shouldCensorLog(String text){
        return text.contains("Session ID is");
    }

    /** Small listener for anything listening to the log */
    public interface eventLogListener {
        void onEventLogged(String text);
    }

    /** Link a log listener to the logger */
    public void setLogListener(eventLogListener logListener){
        this.mLogListenerWeakReference = new WeakReference<>(logListener);
    }

    /** Notifies the event listener, if it exists */
    private void notifyLogListener(String text){
        if(mLogListenerWeakReference == null) return;
        eventLogListener logListener = mLogListenerWeakReference.get();
        if(logListener == null){
            mLogListenerWeakReference = null;
            return;
        }
        logListener.onEventLogged(text);
    }
}
