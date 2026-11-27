import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Opens the building book in the local demo save supplied by the launcher. */
public final class BookPreviewLauncher {
    private static final String MINECRAFT = "net.minecraft.client.Minecraft";
    private static final String STRUCTURE = "com.jgeted.sagadyssey.core.structure.";
    private final Instrumentation agent;
    private ClassLoader loader;
    private Object game;

    private BookPreviewLauncher(Instrumentation agent) {
        this.agent = agent;
    }

    public static void premain(String world, Instrumentation agent) {
        Thread opener = new Thread(() -> {
            try {
                new BookPreviewLauncher(agent).openPreview(world);
            } catch (Exception error) {
                System.err.println("[Building projection] Could not open the preview: " + error);
                error.printStackTrace(System.err);
            }
        }, "building-projection-opener");
        opener.setDaemon(true);
        opener.start();
    }

    private void openPreview(String save) throws Exception {
        Object server = waitForWorld();
        var resources = type("net.minecraft.world.level.storage.LevelResource");
        var worldPath = (Path) call(server, "getWorldPath", field(resources, "ROOT").get(null));
        if (!save.equals(worldPath.normalize().getFileName().toString())) return;

        var client = type(STRUCTURE + "client.BuildingWandClient");
        var packets = type(STRUCTURE + "BuildingWandPackets");
        var options = field(game, "options").get(game);
        var pause = field(options, "pauseOnLostFocus");
        boolean pausedOnFocusLoss = task(game, () -> {
            boolean previous = pause.getBoolean(options);
            pause.setBoolean(options, false);
            return previous;
        });
        try {
            task(server, () -> {
                var players = (List<?>) call(call(server, "getPlayerList"), "getPlayers");
                call(packets, "sendLibrary", players.getFirst(), true);
                return null;
            });
            await(() -> !((List<?>) call(client, "builtin")).isEmpty(), "building library");

            var screen = task(game, () -> {
                Object book = call(client, "panel");
                call(game, "setScreen", book);
                call(book, "openBook");
                field(book, "query").set(book, "\u5c0f\u6c11\u5c45");
                call(book, "refresh");
                call(client, "template", "sagadyssey:house_cottage_small", "\u5c0f\u6c11\u5c45");
                return book;
            });
            await(() -> call(client, "preview") != null && !(boolean) call(client, "busy"), "cottage projection");
            task(game, () -> {
                if (field(game, "screen").get(game) != screen) return null;
                var at = type("net.minecraft.core.BlockPos").getConstructor(int.class, int.class, int.class)
                        .newInstance(4, -59, 94);
                call(client, "setAnchor", at);
                var sketch = field(screen, "sketch").get(screen);
                for (int i = 0; i < 3 && !((Enum<?>) call(sketch, "range")).name().equals("WIDE"); i++) {
                    call(sketch, "nextRange");
                }
                call(screen, "refresh");
                return null;
            });
            await(() -> {
                if (field(game, "screen").get(game) != screen) return false;
                var sketch = field(screen, "sketch").get(screen);
                var scene = call(sketch, "scenery", field(game, "level").get(game), call(client, "anchor"));
                return !((List<?>) call(scene, "faces")).isEmpty();
            }, "nearby terrain");
            System.out.println("[Building projection] READY: cottage, wide view, nearby terrain.");
        } finally {
            task(game, () -> { pause.setBoolean(options, pausedOnFocusLoss); return null; });
        }
    }

    private Object waitForWorld() throws Exception {
        for (int i = 0; i < 360; i++) {
            for (Class<?> loaded : agent.getAllLoadedClasses()) {
                if (!loaded.getName().equals(MINECRAFT)) continue;
                loader = loaded.getClassLoader();
                game = call(loaded, "getInstance");
                if (game == null || field(game, "player").get(game) == null) break;
                Object server = call(game, "getSingleplayerServer");
                if (server != null) return server;
                break;
            }
            Thread.sleep(250);
        }
        throw new IllegalStateException("Timed out waiting for the demo world");
    }

    private void await(Callable<Boolean> check, String description) throws Exception {
        for (int i = 0; i < 120; i++) {
            if (task(game, check)) return;
            Thread.sleep(150);
        }
        throw new IllegalStateException("Timed out waiting for " + description);
    }

    private <T> T task(Object executor, Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        call(executor, "execute", task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, true, loader);
    }

    private Field field(Object target, String name) throws Exception {
        for (Class<?> owner = owner(target); owner != null; owner = owner.getSuperclass()) {
            try {
                Field field = owner.getDeclaredField(name);
                open(owner);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Search the superclass when the field is inherited.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private Object call(Object target, String name, Object... arguments) throws Exception {
        for (Class<?> owner = owner(target); owner != null; owner = owner.getSuperclass()) {
            for (Method method : owner.getDeclaredMethods()) {
                if (!matches(method, name, arguments)) continue;
                open(owner);
                method.setAccessible(true);
                return method.invoke(target instanceof Class<?> ? null : target, arguments);
            }
        }
        for (Method method : owner(target).getMethods()) {
            if (!matches(method, name, arguments)) continue;
            open(method.getDeclaringClass());
            method.setAccessible(true);
            return method.invoke(target instanceof Class<?> ? null : target, arguments);
        }
        throw new NoSuchMethodException(owner(target).getName() + "." + name);
    }

    private static boolean matches(Method method, String name, Object[] arguments) {
        if (!method.getName().equals(name) || method.getParameterCount() != arguments.length) return false;
        var parameters = method.getParameterTypes();
        for (int i = 0; i < parameters.length; i++) {
            Class<?> type = parameters[i] == boolean.class ? Boolean.class : parameters[i];
            if (!type.isInstance(arguments[i])) return false;
        }
        return true;
    }

    private static Class<?> owner(Object target) {
        return target instanceof Class<?> type ? type : target.getClass();
    }

    private void open(Class<?> owner) {
        var module = owner.getModule();
        var launcher = BookPreviewLauncher.class.getModule();
        if (module.isNamed() && !module.isOpen(owner.getPackageName(), launcher)) {
            agent.redefineModule(module, Set.of(), Map.of(), Map.of(owner.getPackageName(), Set.of(launcher)), Set.of(), Map.of());
        }
    }
}
