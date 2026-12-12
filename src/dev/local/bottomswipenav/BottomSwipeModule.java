package dev.local.bottomswipenav;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.VibratorManager;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityManager;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedModule;

public final class BottomSwipeModule extends XposedModule {
    private static final String TAG = "OnePlusBottomSwipe";
    private static final String PACKAGE = "com.android.systemui";
    private static final String BUTTON_CLASS =
            "com.android.systemui.navigationbar.views.buttons.KeyButtonView";
    private static final String NAVIGATION_BAR_VIEW =
            "com.android.systemui.navigationbar.views.NavigationBarView";
    private static final int FLAG_SLIPPERY = 0x20000000;
    private static final int NAVIGATION_THICKNESS_DP = 26;
    private static final String[] BUTTON_IDS = {"recent_apps", "home", "back"};

    private final Map<View, Drag> drags = new WeakHashMap<>(3);
    private final Map<Object, WeakReference<View>> backMarks = new WeakHashMap<>();
    private final Set<MarkLayer> layers = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<ImageView> replacedButtons = Collections.newSetFromMap(new WeakHashMap<>());
    private volatile MarkStyle style;
    private SharedPreferences.OnSharedPreferenceChangeListener styleListener;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        log(Log.INFO, TAG, "Module loaded in " + param.getProcessName());
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!PACKAGE.equals(param.getPackageName()) || Build.VERSION.SDK_INT != 37) {
            return;
        }

        try {
            ClassLoader loader = param.getClassLoader();
            Class.forName("com.oplusos.systemui.navigationbar.OplusNavigationBarView", false, loader);
            Class<?> keyButton = Class.forName(BUTTON_CLASS, false, loader);
            Method touch = keyButton.getDeclaredMethod("onTouchEvent", MotionEvent.class);
            Field nativeLongClick = findNativeLongClickState(keyButton);
            var original = getInvoker(touch).setType(Invoker.Type.ORIGIN);
            Class<?> navigationBar = Class.forName(NAVIGATION_BAR_VIEW, false, loader);
            Class<?> navigationFrame = Class.forName(
                    "com.android.systemui.navigationbar.views.NavigationBarFrame", false, loader);
            Method currentView = navigationBar.getDeclaredMethod("getCurrentView");
            Method dispatch = navigationFrame.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            configureNavigationWindow(loader, navigationBar);
            keepBackMarkHorizontal(loader, navigationBar);
            hook(dispatch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                View frame = (View) chain.getThisObject();
                MotionEvent event = (MotionEvent) chain.getArg(0);
                Drag drag = drags.get(frame);

                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    if (drag != null) {
                        finishHomePress(drag, event, MotionEvent.ACTION_CANCEL);
                        restore(frame, drag);
                    }
                    Edge edge = Edge.of(frame);
                    if (edge == null || !supportsSwipe(frame, event)) {
                        return chain.proceed();
                    }
                    View button = resolveButton(frame, event, edge, currentView);
                    if (button == null || !keyButton.isInstance(button)) {
                        return chain.proceed();
                    }
                    int homeId = frame.getResources().getIdentifier(BUTTON_IDS[1], "id", PACKAGE);
                    drag = new Drag(button, event, edge, button.getId() == homeId);
                    if (drag.home) {
                        drag.homePressed = dispatchHomeTouch(drag, event, MotionEvent.ACTION_DOWN);
                    }
                    drags.put(frame, drag);
                    return true;
                }

                if (drag == null) {
                    return chain.proceed();
                }
                if (!isCustomMode(frame) || Edge.of(frame) != drag.edge) {
                    finishHomePress(drag, event, MotionEvent.ACTION_CANCEL);
                    restore(frame, drag);
                    return chain.proceed();
                }

                // Keep the mark lifted while the hold action opens.
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                        && drag.homePressed && nativeLongClick != null && nativeLongClick.getBoolean(drag.button)) {
                    return true;
                }

                float dx = event.getRawX() - drag.x;
                float dy = event.getRawY() - drag.y;
                float inward = drag.edge.inward(dx, dy);
                float along = Math.abs(drag.edge.side ? dy : dx);
                float density = frame.getResources().getDisplayMetrics().density;
                float travel = Math.max(Math.abs(inward), along);
                float tapSlop = 8 * density;
                boolean swipe = inward >= 18 * density && inward > along * 1.25f;
                boolean inSwipeHold = inward >= 12 * density && inward > along * 1.25f;
                if (drag.homePressed && !drag.swipePress && travel >= tapSlop) {
                    if (event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
                        drag.canceled = true;
                    }
                    finishHomePress(drag, event, MotionEvent.ACTION_CANCEL);
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE:
                        if (drag.swipePress) {
                            // Allow small movements while holding, but cancel if the finger leaves the swipe zone.
                            if (!inSwipeHold) {
                                finishHomePress(drag, event, MotionEvent.ACTION_CANCEL);
                                drag.canceled = true;
                            }
                        } else if (drag.homePressed) {
                            dispatchHomeTouch(drag, event, MotionEvent.ACTION_MOVE);
                        }
                        float lift = !drag.canceled && inward > along ? Math.min(inward * 0.35f, 8 * density) : 0;
                        drag.moveMark(lift);
                        redrawMarks();
                        if (!drag.canceled && swipe && !drag.crossedThreshold) {
                            drag.crossedThreshold = true;
                            if (drag.home) {
                                // Start a new native hold when the swipe reaches the threshold.
                                // ColorOS handles both a quick release and suppressing Home after a long click.
                                drag.swipePress = true;
                                drag.homePressed = dispatchHomeTouch(drag, event, MotionEvent.ACTION_DOWN);
                                drag.swipePress = drag.homePressed;
                            }
                            pulseIfEnabled(frame);
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        restore(frame, drag);
                        boolean tap = drag.farthest < tapSlop && travel < tapSlop
                                && event.getEventTime() - event.getDownTime() < 400;
                        if (drag.homePressed) {
                            finishHomePress(drag, event, !drag.swipePress || swipe
                                    ? MotionEvent.ACTION_UP : MotionEvent.ACTION_CANCEL);
                        } else if (!drag.canceled && (swipe || tap)) {
                            dispatchNativeTap(original, drag.button, event);
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        finishHomePress(drag, event, MotionEvent.ACTION_CANCEL);
                        restore(frame, drag);
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        finishHomePress(drag, event, MotionEvent.ACTION_CANCEL);
                        drag.canceled = true;
                        drag.moveMark(0);
                        redrawMarks();
                        break;
                    default:
                        break;
                }
                drag.farthest = Math.max(drag.farthest, travel);
                return true;
            });
            installAppearance(loader, navigationBar, currentView);
            log(Log.INFO, TAG, "Bottom swipe targets ready");
        } catch (ReflectiveOperationException | RuntimeException exception) {
            log(Log.ERROR, TAG, "Unable to attach bottom swipe targets", exception);
        }
    }

    private void pulseIfEnabled(View frame) {
        MarkStyle current = style;
        if (current == null || !current.haptics()) return;
        int percent = current.intensity();
        var manager = frame.getContext().getSystemService(VibratorManager.class);
        if (manager == null) return;
        var vibrator = manager.getDefaultVibrator();
        if (!vibrator.hasVibrator()) return;
        VibrationAttributes.Builder attributes = new VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH);
        try {
            // Honor the module's explicit opt-in independently of the global touch feedback setting.
            VibrationAttributes.Builder.class.getMethod("setFlags", int.class).invoke(attributes, 2);
        } catch (ReflectiveOperationException ignored) {}

        try {
            vibrator.vibrate(colorOsPulse(percent), attributes.build());
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            try {
                int amplitude = vibrator.hasAmplitudeControl() ? Math.round(percent * 255f / 100)
                        : VibrationEffect.DEFAULT_AMPLITUDE;
                vibrator.vibrate(VibrationEffect.createOneShot(12 + percent / 3, amplitude), attributes.build());
            } catch (RuntimeException ignored) {
                frame.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE,
                        HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING | HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            }
        }
    }

    private VibrationEffect colorOsPulse(int percent) throws ReflectiveOperationException {
        // ColorOS remaps Android one-shots to a fixed touch strength. Its own segment preserves the slider value.
        Class<?> segment = Class.forName("android.os.vibrator.OplusPrebakedSegment");
        var pulse = segment.getDeclaredConstructor(int.class, int.class, long.class, int.class, boolean.class, int.class);
        Object tick = pulse.newInstance(1, 2, 45L, percent * 24, true, VibrationAttributes.USAGE_TOUCH);
        Class<?> composed = Class.forName("android.os.VibrationEffect$Composed");
        return (VibrationEffect) composed.getDeclaredConstructor(List.class, int.class).newInstance(List.of(tick), -1);
    }

    private void installAppearance(ClassLoader loader, Class<?> navigationBar, Method currentView)
            throws ReflectiveOperationException {
        Class<?> keyDrawable = Class.forName(
                "com.android.systemui.navigationbar.views.buttons.KeyButtonDrawable", false, loader);
        Method intensity = keyDrawable.getDeclaredMethod("getDarkIntensity");
        intensity.setAccessible(true);
        currentView.setAccessible(true);
        Method layout = navigationBar.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
        Method setIntensity = keyDrawable.getDeclaredMethod("setDarkIntensity", float.class);
        Method drawStockIcon = keyDrawable.getDeclaredMethod("draw", Canvas.class);

        SharedPreferences prefs = getRemotePreferences(MarkStyle.GROUP);
        Handler main = new Handler(Looper.getMainLooper());
        styleListener = (preferences, key) -> main.post(() -> {
            style = MarkStyle.read(preferences);
            redrawMarks();
        });
        prefs.registerOnSharedPreferenceChangeListener(styleListener);
        style = MarkStyle.read(prefs);

        hook(drawStockIcon).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Drawable icon = (Drawable) chain.getThisObject();
            // ColorOS can replace or retint the icon between layouts. Suppress the draw itself.
            if (icon.getCallback() instanceof ImageView button && replacedButtons.contains(button)
                    && button.getDrawable() == icon && isCustomMode(button)) return null;
            return chain.proceed();
        });

        var byBar = new WeakHashMap<View, WeakReference<MarkLayer>>();
        hook(layout).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            View bar = (View) chain.getThisObject();
            var reference = byBar.get(bar);
            MarkLayer layer = reference == null ? null : reference.get();
            View container = (View) currentView.invoke(bar);
            if (container == null || !isCustomMode(bar) || Edge.of(bar) == null) {
                if (layer != null) layer.update(null);
                return result;
            }
            if (layer == null) {
                layer = new MarkLayer(bar, keyDrawable, intensity);
                bar.getOverlay().add(layer);
                byBar.put(bar, new WeakReference<>(layer));
                layers.add(layer);
            }
            layer.update(container);
            return result;
        });
        hook(setIntensity).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            redrawMarks();
            return result;
        });
        log(Log.INFO, TAG, "Appearance controls connected");
    }

    private void redrawMarks() {
        for (MarkLayer layer : layers) layer.invalidateSelf();
    }

    private final class MarkLayer extends Drawable {
        private final View bar;
        private final Class<?> keyDrawable;
        private final Method intensity;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ImageView[] buttons = new ImageView[BUTTON_IDS.length];
        private final int[] origin = new int[2];
        private final int[] location = new int[2];
        private Drawable stockBackground;
        private boolean transparent;

        MarkLayer(View bar, Class<?> keyDrawable, Method intensity) {
            this.bar = bar;
            this.keyDrawable = keyDrawable;
            this.intensity = intensity;
        }

        void update(View container) {
            if (container != null && (!transparent || bar.getBackground() != null)) {
                stockBackground = bar.getBackground();
                bar.setBackground(null);
                transparent = true;
            } else if (container == null && transparent) {
                if (bar.getBackground() == null) bar.setBackground(stockBackground);
                stockBackground = null;
                transparent = false;
            }
            for (int i = 0; i < buttons.length; i++) {
                int id = bar.getResources().getIdentifier(BUTTON_IDS[i], "id", PACKAGE);
                View child = container == null ? null : container.findViewById(id);
                ImageView next = child instanceof ImageView ? (ImageView) child : null;
                ImageView old = buttons[i];
                if (old == next) continue;
                if (old != null) {
                    replacedButtons.remove(old);
                    old.invalidate();
                }
                buttons[i] = next;
                if (next != null) {
                    replacedButtons.add(next);
                    next.invalidate();
                }
            }
            setBounds(0, 0, bar.getWidth(), bar.getHeight());
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            MarkStyle current = style;
            Edge edge = Edge.of(bar);
            if (current == null || edge == null || !isCustomMode(bar)) return;
            float scale = bar.getResources().getDisplayMetrics().density;
            float length = edge.side ? bar.getHeight() : bar.getWidth();
            float middle = length / 2f;
            float step = current.step(length, scale);
            bar.getLocationOnScreen(origin);
            for (int index = 0; index < buttons.length; index++) {
                ImageView button = buttons[index];
                if (button == null || !button.isShown()) continue;
                button.getLocationOnScreen(location);
                int lane = current.backOnLeft() ? 1 - index : index - 1;
                float laneCenter = middle + lane * step;
                float x = edge.side ? bar.getWidth() / 2f + button.getTranslationX() : laneCenter;
                float y = edge.side ? laneCenter : location[1] - origin[1] + button.getHeight() / 2f;
                float dark = 0;
                Drawable icon = button.getDrawable();
                if (keyDrawable.isInstance(icon)) {
                    try { dark = (float) intensity.invoke(icon); } catch (ReflectiveOperationException ignored) {}
                }
                current.draw(canvas, paint, x, y, scale, dark, edge.side);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void configureNavigationWindow(ClassLoader loader, Class<?> navigationBar)
            throws ReflectiveOperationException {
        Class<?> controller = Class.forName("com.android.systemui.navigationbar.views.NavigationBar", false, loader);
        installNativeHomeHoldHaptics(controller);
        Method currentBar = controller.getDeclaredMethod("getView");
        Method layoutParams = controller.getDeclaredMethod("getBarLayoutParamsForRotation", int.class, WindowMetrics.class);
        Method slippery = navigationBar.getDeclaredMethod("setSlippery", boolean.class);
        Class<?> providerType = Class.forName("android.view.InsetsFrameProvider", false, loader);
        Field providedInsets = WindowManager.LayoutParams.class.getField("providedInsets");
        Method providerKind = providerType.getMethod("getType");
        Method setInsetsSize = providerType.getMethod("setInsetsSize", Insets.class);
        Method setInsetsFlags = providerType.getMethod("setFlags", int.class, int.class);
        int suppressScrim = Class.forName("android.view.InsetsSource", false, loader)
                .getField("FLAG_SUPPRESS_SCRIM").getInt(null);
        currentBar.setAccessible(true);
        hook(layoutParams).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            WindowManager.LayoutParams result = (WindowManager.LayoutParams) chain.proceed();
            View bar = (View) currentBar.invoke(chain.getThisObject());
            if (result == null || bar == null || !isCustomMode(bar)) return result;
            Object[] providers = (Object[]) providedInsets.get(result);
            if (providers == null) return result;
            int thickness = Math.round(NAVIGATION_THICKNESS_DP * bar.getResources().getDisplayMetrics().density);
            for (Object provider : providers) {
                if ((int) providerKind.invoke(provider) == WindowInsets.Type.navigationBars()) {
                    Edge edge = Edge.stockSide(result.gravity, bar.getLayoutDirection());
                    Insets inset = switch (edge) {
                        case LEFT -> Insets.of(thickness, 0, 0, 0);
                        case RIGHT -> Insets.of(0, 0, thickness, 0);
                        case BOTTOM -> Insets.of(0, 0, 0, thickness);
                    };
                    setInsetsSize.invoke(provider, inset);
                    setInsetsFlags.invoke(provider, suppressScrim, suppressScrim);
                    // Preserve ColorOS's left or right gravity when it chooses a side rail.
                    if (!edge.side) result.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                    result.width = edge.side ? thickness : WindowManager.LayoutParams.MATCH_PARENT;
                    result.height = edge.side ? WindowManager.LayoutParams.MATCH_PARENT : thickness;
                    result.flags &= ~FLAG_SLIPPERY;
                    return result;
                }
            }
            return result;
        });
        hook(slippery).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (isCustomMode((View) chain.getThisObject())) {
                return chain.proceed(new Object[]{false});
            }
            return chain.proceed();
        });
    }

    private void installNativeHomeHoldHaptics(Class<?> navigationBar) {
        try {
            Method homeLongClick = navigationBar.getDeclaredMethod("onHomeLongClick", View.class);
            hook(homeLongClick).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View button = (View) chain.getArg(0);
                if (!Boolean.TRUE.equals(result)) {
                    for (Drag drag : drags.values()) {
                        if (drag.button == button && drag.homePressed && !drag.swipePress && !drag.canceled) {
                            pulseIfEnabled(button);
                            break;
                        }
                    }
                }
                return result;
            });
        } catch (NoSuchMethodException unavailable) {
            log(Log.WARN, TAG, "Native Home hold feedback unavailable", unavailable);
        }
    }

    private void keepBackMarkHorizontal(ClassLoader loader, Class<?> navigationBar) throws ReflectiveOperationException {
        Class<?> keyDrawable = Class.forName(
                "com.android.systemui.navigationbar.views.buttons.KeyButtonDrawable", false, loader);
        Method setRotation = keyDrawable.getDeclaredMethod("setRotation", float.class);
        Method orientBack = navigationBar.getDeclaredMethod("orientBackButton", keyDrawable);
        hook(setRotation).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            WeakReference<View> reference = backMarks.get(chain.getThisObject());
            View bar = reference == null ? null : reference.get();
            if (bar != null && isCustomMode(bar)) {
                return chain.proceed(new Object[]{0f});
            }
            return chain.proceed();
        });
        hook(orientBack).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            View bar = (View) chain.getThisObject();
            Object drawable = chain.getArg(0);
            if (drawable != null) {
                if (isCustomMode(bar)) backMarks.put(drawable, new WeakReference<>(bar));
                else backMarks.remove(drawable);
            }
            return chain.proceed();
        });
    }

    private boolean supportsSwipe(View frame, MotionEvent event) {
        if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                || frame.getDisplay() == null || frame.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) {
            return false;
        }
        AccessibilityManager accessibility = frame.getContext().getSystemService(AccessibilityManager.class);
        return (accessibility == null || !accessibility.isTouchExplorationEnabled()) && isCustomMode(frame);
    }

    private View resolveButton(View frame, MotionEvent event, Edge edge, Method currentView)
            throws ReflectiveOperationException {
        var resources = frame.getResources();
        View bar = frame.findViewById(resources.getIdentifier("navigation_bar_view", "id", PACKAGE));
        if (bar == null) {
            return null;
        }
        View container = (View) currentView.invoke(bar);
        if (container == null) {
            return null;
        }
        MarkStyle current = style;
        float scale = resources.getDisplayMetrics().density;
        float length = edge.side ? bar.getHeight() : bar.getWidth();
        int[] position = new int[2];
        bar.getLocationOnScreen(position);
        float axis = edge.side ? event.getRawY() - position[1] : event.getRawX() - position[0];
        float middle = length / 2f;
        float halfZone = current == null ? length / 6f : current.step(length, scale) / 2;
        int zone = axis < middle - halfZone ? 0 : axis > middle + halfZone ? 2 : 1;
        if (current != null && current.backOnLeft()) zone = 2 - zone;
        View button = container.findViewById(resources.getIdentifier(BUTTON_IDS[zone], "id", PACKAGE));
        return button != null && button.isShown() ? button : null;
    }

    private boolean isCustomMode(View view) {
        Display display = view.getDisplay();
        if (display != null && display.getDisplayId() != Display.DEFAULT_DISPLAY) return false;
        var resources = view.getResources();
        int mode = resources.getIdentifier("config_navBarInteractionMode", "integer", "android");
        return mode != 0 && resources.getInteger(mode) == 0;
    }

    private void restore(View frame, Drag drag) {
        drags.remove(frame);
        drag.moveMark(0);
        redrawMarks();
    }

    private void finishHomePress(Drag drag, MotionEvent event, int action) {
        if (!drag.homePressed) return;
        drag.homePressed = false;
        dispatchHomeTouch(drag, event, action);
        drag.swipePress = false;
    }

    private static Field findNativeLongClickState(Class<?> keyButton) {
        try {
            Field state = keyButton.getDeclaredField("mLongClicked");
            state.setAccessible(true);
            return state;
        } catch (NoSuchFieldException unavailable) {
            return null;
        }
    }

    private boolean dispatchHomeTouch(Drag drag, MotionEvent source, int action) {
        // Deliver a real press sequence so ColorOS keeps its configured Home hold action.
        View button = drag.button;
        MotionEvent touch = MotionEvent.obtainNoHistory(source);
        boolean originalHaptics = button.isHapticFeedbackEnabled();
        try {
            if (style != null) button.setHapticFeedbackEnabled(false);
            touch.setLocation(button.getWidth() / 2f + (drag.swipePress ? 0 : source.getRawX() - drag.x),
                    button.getHeight() / 2f + (drag.swipePress ? 0 : source.getRawY() - drag.y));
            touch.setAction(action);
            return button.dispatchTouchEvent(touch);
        } finally {
            button.setHapticFeedbackEnabled(originalHaptics);
            touch.recycle();
        }
    }

    private void dispatchNativeTap(Invoker<?, Method> original, View button, MotionEvent source)
            throws ReflectiveOperationException {
        float x = button.getWidth() / 2f;
        float y = button.getHeight() / 2f;
        MotionEvent tap = MotionEvent.obtain(source);
        boolean originalHaptics = button.isHapticFeedbackEnabled();
        try {
            if (style != null) button.setHapticFeedbackEnabled(false);
            tap.setLocation(x, y);
            tap.setAction(MotionEvent.ACTION_DOWN);
            original.invoke(button, tap);
            tap.setAction(MotionEvent.ACTION_UP);
            original.invoke(button, tap);
        } finally {
            button.setHapticFeedbackEnabled(originalHaptics);
            tap.recycle();
        }
    }

    private enum Edge {
        LEFT(true, 1), RIGHT(true, -1), BOTTOM(false, -1);

        final boolean side;
        final int sign;

        Edge(boolean side, int sign) {
            this.side = side;
            this.sign = sign;
        }

        float inward(float dx, float dy) {
            return sign * (side ? dx : dy);
        }

        static Edge stockSide(int gravity, int layoutDirection) {
            return switch (Gravity.getAbsoluteGravity(gravity, layoutDirection) & Gravity.HORIZONTAL_GRAVITY_MASK) {
                case Gravity.LEFT -> LEFT;
                case Gravity.RIGHT -> RIGHT;
                default -> BOTTOM;
            };
        }

        static Edge of(View view) {
            int width = view.getWidth();
            int height = view.getHeight();
            if (width == 0 || height == 0) return null;
            if (width >= height * 2) return BOTTOM;
            if (height < width * 2
                    || !(view.getRootView().getLayoutParams() instanceof WindowManager.LayoutParams window)) return null;
            Edge edge = stockSide(window.gravity, view.getLayoutDirection());
            return edge.side ? edge : null;
        }
    }

    private static final class Drag {
        final View button;
        final Edge edge;
        final float x;
        final float y;
        final float translation;
        final boolean home;
        float farthest;
        boolean canceled;
        boolean crossedThreshold;
        boolean homePressed;
        boolean swipePress;

        Drag(View button, MotionEvent event, Edge edge, boolean home) {
            this.button = button;
            this.edge = edge;
            this.home = home;
            x = event.getRawX();
            y = event.getRawY();
            translation = edge.side ? button.getTranslationX() : button.getTranslationY();
        }

        void moveMark(float lift) {
            float offset = translation + edge.sign * lift;
            if (edge.side) button.setTranslationX(offset);
            else button.setTranslationY(offset);
        }
    }
}
