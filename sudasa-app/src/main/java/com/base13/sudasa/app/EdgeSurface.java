package com.base13.sudasa.app;

import com.sun.jna.Callback;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import com.base13.sudasa.core.news.WebFilter;

/**
 * Draws websites with the Edge browser that is part of Windows (WebView2). Windows keeps it up to date, and it shows every script correctly.
 * The browser is a window of its own inside SuDasa's window, so this class keeps it exactly over {@link #node()}.
 * The numbers are positions in the interfaces that Microsoft publishes in WebView2.h; they never change.
 */
final class EdgeSurface extends WebSurface {

    private static final Logger LOG = Logger.getLogger(EdgeSurface.class.getName());

    private static final String ENVIRONMENT_10 = "ee0eb9df-6f12-46ce-b53f-3f47b9c928e0";
    private static final String VIEW_4 = "20d02d59-6df2-42dc-bd06-f98a694b1302";
    private static final String VIEW_8 = "e9632730-6e1e-43ab-b7b8-7b2c9e62e094";
    private static final String SETTINGS_4 = "cb56846c-4168-4d53-b04f-03b6d6796ff2";
    private static final int MEDIA = 4;
    private static final int DENY = 2;

    // ---- The little of COM that is needed

    private static int call(Pointer object, int method, Object... arguments) {
        Object[] all = new Object[arguments.length + 1];
        all[0] = object;
        for (int i = 0; i < arguments.length; i++) all[i + 1] = arguments[i] instanceof String s ? new WString(s) : arguments[i];
        return Function.getFunction(object.getPointer(0).getPointer((long) method * com.sun.jna.Native.POINTER_SIZE)).invokeInt(all);
    }

    private static void must(int result, String what) {
        if (result < 0) throw new IllegalStateException(what + " failed: 0x" + Integer.toHexString(result));
    }

    private static Pointer get(Pointer object, int method) {
        PointerByReference out = new PointerByReference();
        must(call(object, method, out), "Reading " + method);
        return out.getValue();
    }

    private static boolean is(Pointer object, int method) {
        IntByReference out = new IntByReference();
        return call(object, method, out) >= 0 && out.getValue() != 0;
    }

    private static String text(Pointer object, int method) {
        Pointer p = get(object, method);
        if (p == null) return "";
        String text = p.getWideString(0);
        Ole32.INSTANCE.CoTaskMemFree(p);
        return text;
    }

    private static Pointer as(Pointer object, String type) {
        PointerByReference out = new PointerByReference();
        return call(object, 0, new Guid.GUID.ByReference(new Guid.GUID("{" + type + "}")), out) < 0 ? null : out.getValue();
    }

    /** A RECT, handed over as a value. */
    @com.sun.jna.Structure.FieldOrder({"left", "top", "right", "bottom"})
    public static final class Area extends com.sun.jna.Structure implements com.sun.jna.Structure.ByValue {
        public int left;
        public int top;
        public int right;
        public int bottom;
    }

    private static void release(Pointer object) { if (object != null) call(object, 2); }

    public interface Query extends Callback { int invoke(Pointer self, Pointer type, Pointer out); }
    public interface Count extends Callback { int invoke(Pointer self); }
    public interface Event extends Callback { int invoke(Pointer self, Pointer sender, Pointer arguments); }
    public interface Completed extends Callback { int invoke(Pointer self, int result, Pointer made); }

    private static final List<Object> KEPT = new ArrayList<>();
    private static final Count COUNT = self -> 1;

    /** An object that the browser calls back. It is never freed, because the browser may still hold it after closing. */
    private static Pointer handler(String type, Callback invoke) {
        Guid.GUID unknown = new Guid.GUID("{00000000-0000-0000-C000-000000000046}");
        Guid.GUID own = new Guid.GUID("{" + type + "}");
        Query query = (self, wanted, out) -> {
            Guid.GUID guid = new Guid.GUID(wanted);
            boolean mine = guid.equals(unknown) || guid.equals(own);
            out.setPointer(0, mine ? self : null);
            return mine ? 0 : 0x80004002;
        };
        int size = com.sun.jna.Native.POINTER_SIZE;
        Memory methods = new Memory(4L * size);
        Memory object = new Memory(size);
        Callback[] all = {query, COUNT, COUNT, invoke};
        for (int i = 0; i < all.length; i++) methods.setPointer((long) i * size, com.sun.jna.CallbackReference.getFunctionPointer(all[i]));
        object.setPointer(0, methods);
        KEPT.addAll(List.of(query, invoke, methods, object));
        return object;
    }

    // ---- One browser for all websites

    private static NativeLibrary loader;
    private static Pointer environment;
    private static List<Consumer<Pointer>> waiting;
    private static Boolean possible;

    /** True if this is Windows and its Edge browser can be used. */
    static boolean possible() {
        if (possible != null) return possible;
        if (!System.getProperty("os.name").startsWith("Windows") || !System.getProperty("os.arch").equals("amd64")) return possible = false;
        try {
            Path file = Files.createTempDirectory("sudasa-browser-").resolve("WebView2Loader.dll");
            try (var in = EdgeSurface.class.getResourceAsStream("edge/WebView2Loader.dll")) { Files.copy(in, file); }
            loader = NativeLibrary.getInstance(file.toString());
            PointerByReference version = new PointerByReference();
            possible = loader.getFunction("GetAvailableCoreWebView2BrowserVersionString").invokeInt(new Object[] {null, version}) >= 0 && version.getValue() != null;
            LOG.info("Edge browser: " + (possible ? version.getValue().getWideString(0) : "not there"));
        } catch (Exception | LinkageError e) {
            LOG.log(Level.WARNING, "The Edge browser can't be used", e);
            possible = false;
        }
        return possible;
    }

    private static void environment(File store, Consumer<Pointer> then) {
        if (environment != null) {
            then.accept(environment);
            return;
        }
        boolean first = waiting == null;
        if (first) waiting = new ArrayList<>();
        waiting.add(then);
        if (!first) return;
        Completed done = (self, result, made) -> {
            if (result >= 0 && made != null) environment = as(made, ENVIRONMENT_10);
            List<Consumer<Pointer>> all = waiting;
            waiting = null;
            if (environment == null) LOG.warning("Edge did not start: 0x" + Integer.toHexString(result));
            all.forEach(c -> c.accept(environment));
            return 0;
        };
        int result = loader.getFunction("CreateCoreWebView2EnvironmentWithOptions").invokeInt(new Object[] {null, new WString(new File(store, "edge").getPath()), null,
                handler("4e8a3389-c9d8-4bd2-b6b5-124fee6cc14d", done)});
        if (result < 0) done.invoke(null, result, null);
    }

    // ---- One website

    private final Pane place = new Pane();
    private final String clean;
    private final Runnable giveUp;
    private final Runnable follow = this::follow;
    private final javafx.event.EventHandler<javafx.scene.input.MouseEvent> focus = e -> focusBack();
    private Scene scene;
    private WinDef.HWND window;
    private Pointer controller;
    private Pointer view;
    private String wanted;
    private String lastPlace = "";
    private boolean closed;

    /** {@code giveUp} runs if Edge can't be used after all. */
    EdgeSurface(File store, String clean, Runnable giveUp) {
        this.clean = clean;
        this.giveUp = giveUp;
        place.sceneProperty().addListener((o, was, now) -> attach(now));
        loading.set(true);
        // The browser needs the window, which may not be there yet.
        javafx.application.Platform.runLater(() -> {
            if (closed) return;
            try {
                if (place.getScene() == null || !(place.getScene().getWindow() instanceof Stage stage)) throw new IllegalStateException("There is no window yet");
                window = handle(stage);
                environment(store, this::create);
            } catch (RuntimeException | LinkageError e) {
                fail(e);
            }
        });
    }

    @Override Node node() { return place; }

    private void fail(Throwable e) {
        LOG.log(Level.WARNING, "Edge can't show this website", e);
        close();
        giveUp.run();
    }

    /** JavaFX does not tell which window of Windows is its own, so the title says it for a moment. */
    private static WinDef.HWND handle(Stage stage) {
        String title = stage.getTitle();
        String mark = UUID.randomUUID().toString();
        stage.setTitle(mark);
        WinDef.HWND found = User32.INSTANCE.FindWindow(null, mark);
        stage.setTitle(title);
        if (found == null) throw new IllegalStateException("The window was not found");
        return found;
    }

    private void create(Pointer browser) {
        if (closed) return;
        if (browser == null) {
            fail(new IllegalStateException("Edge did not start"));
            return;
        }
        Completed done = (self, result, made) -> {
            if (closed) {
                if (made != null) call(made, 24);
                return 0;
            }
            try {
                must(result, "Opening the browser");
                call(made, 1);
                controller = made;
                view = get(made, 25);
                prepare();
                follow();
                if (wanted != null) load(wanted);
            } catch (RuntimeException e) {
                fail(e);
            }
            return 0;
        };
        try {
            Pointer options = get(browser, 20);
            must(call(options, 6, 1), "Choosing a private window");
            must(call(browser, 21, window, options, handler("6c4819f3-c9b7-4260-8127-c9f5bde7f68c", done)), "Opening the browser");
            release(options);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void on(Pointer object, int method, String type, BiConsumer<Pointer, Pointer> action) {
        Event event = (self, sender, arguments) -> {
            try {
                if (!closed) action.accept(sender, arguments);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "A browser event was lost", e);
            }
            return 0;
        };
        must(call(object, method, handler(type, event), new Memory(8)), "Listening to " + method);
    }

    private void prepare() {
        Pointer settings = get(view, 3);
        for (int off : new int[] {6, 8, 10, 12, 16}) call(settings, off, 0);
        Pointer more = as(settings, SETTINGS_4);
        if (more != null) {
            call(more, 26, 0);
            call(more, 28, 0);
            release(more);
        }
        release(settings);
        must(call(view, 27, clean, null), "Adding the filter");
        Pointer sound = as(view, VIEW_8);
        if (sound != null) {
            call(sound, 84, 1);
            release(sound);
        }
        on(view, 7, "9adbe429-f36d-432b-9ddc-f8881fbd76e3", (v, a) -> {
            String to = text(a, 3);
            if (!to.matches("(?i)(https?:|about:blank).*") || WebFilter.advert(to)) {
                call(a, 8, 1);
                return;
            }
            failed.set(false);
            loading.set(true);
        });
        // Pages inside the page.
        on(view, 17, "9adbe429-f36d-432b-9ddc-f8881fbd76e3", (v, a) -> { if (!text(a, 3).startsWith("about:")) call(a, 8, 1); });
        on(view, 15, "d33a35bf-1c49-4f98-93ab-006e0533fe1c", (v, a) -> {
            loading.set(false);
            IntByReference why = new IntByReference();
            call(a, 4, why);
            // 9 and 14: stopped, because another page was chosen.
            failed.set(!is(a, 3) && why.getValue() != 9 && why.getValue() != 14);
        });
        on(view, 11, "3c067f9f-5388-4772-8b48-79f7ef1ab37c", (v, a) -> address.set(text(view, 4).replace("about:blank", "")));
        on(view, 13, "c79a420c-efd9-4058-9295-3e8b4bcab645", (v, a) -> {
            canGoBack.set(is(view, 38));
            canGoForward.set(is(view, 39));
        });
        on(view, 46, "f5f2b923-953e-4042-9f95-f3a118e1afd4", (v, a) -> title.set(text(view, 48)));
        on(view, 23, "15e1c6a3-c72a-4df3-91d7-d097fbec6bfd", (v, a) -> call(a, 7, DENY));
        on(view, 25, "79e0aea4-990b-42d9-aa1d-0fcc2e5bc7f1", (v, a) -> {
            loading.set(false);
            failed.set(true);
        });
        on(view, 44, "d4c185fe-c81c-4989-97af-2d3fa7ab5651", (v, a) -> {
            call(a, 6, 1);
            String to = text(a, 3);
            if (is(a, 8) && !WebFilter.advert(to) && WebFilter.sameSite(to, address.get())) load(to);
        });
        Pointer downloads = as(view, VIEW_4);
        if (downloads != null) {
            on(downloads, 75, "efedc989-c396-41ca-83f7-07f845a55724", (v, a) -> call(a, 5, 1));
            release(downloads);
        }
        on(view, 55, "ab00b74c-15f1-4646-80e8-e76341d25d71", (v, a) -> {
            IntByReference kind = new IntByReference();
            call(a, 7, kind);
            Pointer request = get(a, 3);
            boolean block = kind.getValue() == MEDIA || WebFilter.advert(text(request, 3));
            release(request);
            if (!block) return;
            PointerByReference refusal = new PointerByReference();
            must(call(environment, 4, null, 403, "Blocked", "", refusal), "Refusing");
            call(a, 5, refusal.getValue());
            release(refusal.getValue());
        });
        must(call(view, 57, "*", 0), "Watching what is loaded");
    }

    // ---- Keeping the browser in its place

    private void attach(Scene now) {
        if (scene != null) {
            scene.removePostLayoutPulseListener(follow);
            scene.removeEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, focus);
        }
        scene = now;
        if (now != null) {
            now.addPostLayoutPulseListener(follow);
            now.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, focus);
        }
        follow();
    }

    /** A click outside the website gives the keyboard back to SuDasa. */
    private void focusBack() { if (controller != null && window != null) User32.INSTANCE.SetFocus(window); }

    private void follow() {
        if (controller == null || closed) return;
        boolean shown = place.getScene() != null;
        for (Node n = place; n != null; n = n.getParent()) shown &= n.isVisible();
        Bounds b = place.localToScene(place.getLayoutBounds());
        double x = shown ? place.getScene().getWindow().getOutputScaleX() : 1;
        double y = shown ? place.getScene().getWindow().getOutputScaleY() : 1;
        Area r = new Area();
        r.left = (int) Math.round(b.getMinX() * x);
        r.top = (int) Math.round(b.getMinY() * y);
        r.right = (int) Math.round(b.getMaxX() * x);
        r.bottom = (int) Math.round(b.getMaxY() * y);
        shown &= r.right > r.left && r.bottom > r.top;
        String now = shown + " " + r.left + " " + r.top + " " + r.right + " " + r.bottom;
        if (now.equals(lastPlace)) return;
        lastPlace = now;
        if (shown) call(controller, 6, r);
        call(controller, 4, shown ? 1 : 0);
    }

    /** True if the website is on the screen now. */
    boolean onScreen() { return controller != null && is(controller, 3); }

    @Override void load(String address) {
        wanted = address;
        if (view != null) call(view, 5, address);
    }

    @Override void back() { if (view != null) call(view, 40); }
    @Override void forward() { if (view != null) call(view, 41); }
    @Override void reload() { if (view != null) call(view, 31); }
    @Override void run(String script) { if (view != null) call(view, 29, script, null); }

    @Override void close() {
        if (closed) return;
        closed = true;
        attach(null);
        if (controller != null) {
            call(controller, 24);
            release(view);
            release(controller);
            view = null;
            controller = null;
        }
    }
}
