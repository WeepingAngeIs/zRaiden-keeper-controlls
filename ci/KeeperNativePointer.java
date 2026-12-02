import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Robot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;

/** Native OS pointer input in the fixture's private Xvfb, using only the pinned JDK. */
public final class KeeperNativePointer {
    private static int number(String json, String key) {
        var match = Pattern.compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        if (!match.find()) throw new IllegalStateException("Missing pointer field " + key);
        return Integer.parseInt(match.group(1));
    }

    private static void write(Path directory, String name, String json) throws Exception {
        Path target = directory.resolve(name), temporary = directory.resolve(name + ".tmp");
        Files.writeString(temporary, json + "\n");
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public static void main(String[] args) throws Exception {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))
                || !"github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT"))
                || !"WeepingAngeIs/zRaiden-keeper-controlls".equals(System.getenv("GITHUB_REPOSITORY"))
                || args.length != 1 || GraphicsEnvironment.isHeadless())
            throw new IllegalStateException("Native input is restricted to the hosted disposable Xvfb fixture");
        String runtime = System.getProperty("java.runtime.version");
        if (!"21.0.13.1+2-LTS".equals(runtime)) throw new IllegalStateException("Unexpected native input JDK");
        Path directory = Path.of(args[0]).toAbsolutePath().normalize();
        if (!directory.endsWith("build/ui-evidence") || !Files.isDirectory(directory))
            throw new IllegalStateException("Unexpected fixture input directory");
        Robot robot = new Robot();
        var bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .getDefaultConfiguration().getBounds();
        write(directory, "native-pointer-status.json", "{\"ready\":true,\"input\":\"jdk21_robot_native_queue\",\"java_runtime\":\""
                + runtime + "\",\"run_id\":\"" + System.getenv("GITHUB_RUN_ID") + "\",\"commit\":\""
                + System.getenv("GITHUB_SHA") + "\"}");
        long deadline = System.nanoTime() + 840_000_000_000L;
        int previous = 0;
        while (System.nanoTime() < deadline) {
            Path request = directory.resolve("native-pointer-request.json");
            if (Files.isRegularFile(request)) {
                String json = Files.readString(request);
                int sequence = number(json, "sequence");
                if (sequence > previous) {
                    int x = number(json, "screen_x"), y = number(json, "screen_y");
                    int left = number(json, "window_x"), top = number(json, "window_y");
                    int width = number(json, "window_width"), height = number(json, "window_height");
                    if (sequence != previous + 1 || sequence > 2 || width != 960 || height != 720
                            || !bounds.contains(x, y) || x <= left || x >= left + width
                            || y <= top || y >= top + height)
                        throw new IllegalStateException("Pointer request is outside the owned compact fixture window");
                    robot.mouseMove(x, y);
                    var actual = MouseInfo.getPointerInfo().getLocation();
                    for (int wait = 0; wait < 25 && (actual.x != x || actual.y != y); wait++) {
                        Thread.sleep(20);
                        actual = MouseInfo.getPointerInfo().getLocation();
                    }
                    if (actual.x != x || actual.y != y) throw new IllegalStateException("Native OS pointer did not reach its requested coordinates");
                    write(directory, "native-pointer-result.json", "{\"sequence\":" + sequence
                            + ",\"screen_x\":" + actual.x + ",\"screen_y\":" + actual.y
                            + ",\"input\":\"jdk21_robot_native_queue\",\"game_state_setters\":false}");
                    previous = sequence;
                    System.out.println("NATIVE_POINTER_INPUT " + sequence + " " + actual.x + " " + actual.y);
                }
            }
            Thread.sleep(20);
        }
        throw new IllegalStateException("Native pointer helper exceeded its hosted deadline");
    }
}
