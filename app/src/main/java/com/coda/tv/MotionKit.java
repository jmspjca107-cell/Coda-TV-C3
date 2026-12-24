package com.coda.tv;

import android.graphics.Color;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Lightweight, allocation-free spring physics, easing curves, elastic pill tracking,
 * hover-lift focus springs, and scroll-reveal state for 60fps Android TV Canvas UI.
 */
final class MotionKit {

    private MotionKit() {}

    // ---- Easing Curves ----

    static float clamp01(float t) {
        return t <= 0f ? 0f : (t >= 1f ? 1f : t);
    }

    static float easeOutCubic(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    static float easeOutQuart(float t) {
        float u = 1f - clamp01(t);
        float u2 = u * u;
        return 1f - u2 * u2;
    }

    static float easeInOutCubic(float t) {
        float x = clamp01(t);
        return x < 0.5f ? 4f * x * x * x : 1f - (float) Math.pow(-2f * x + 2f, 3) / 2f;
    }

    static float easeOutBack(float t, float overshoot) {
        float u = clamp01(t) - 1f;
        return 1f + (overshoot + 1f) * u * u * u + overshoot * u * u;
    }

    static int scaleAlpha(int color, float alphaFactor) {
        float a = clamp01(alphaFactor);
        int origA = Color.alpha(color);
        int newA = Math.max(0, Math.min(255, Math.round(origA * a)));
        return Color.argb(newA, Color.red(color), Color.green(color), Color.blue(color));
    }

    static int lerpColor(int a, int b, float t) {
        float f = clamp01(t);
        int aA = Color.alpha(a), aR = Color.red(a), aG = Color.green(a), aB = Color.blue(a);
        int bA = Color.alpha(b), bR = Color.red(b), bG = Color.green(b), bB = Color.blue(b);
        return Color.argb(
            Math.round(aA + (bA - aA) * f),
            Math.round(aR + (bR - aR) * f),
            Math.round(aG + (bG - aG) * f),
            Math.round(aB + (bB - aB) * f)
        );
    }

    /**
     * Tactile press-and-rebound scale multiplier ("先蓄力压缩 -> 轻弹回位"):
     * Compresses gently to ~0.952 in first 70ms, then springs back smoothly by 210ms.
     */
    static float pressScale(long nowMs, long pressStartMs) {
        if (pressStartMs <= 0L) return 1f;
        long elapsed = nowMs - pressStartMs;
        if (elapsed < 0L || elapsed >= 220L) return 1f;
        if (elapsed < 72L) {
            float u = easeOutCubic(elapsed / 72f);
            return 1f - 0.048f * u;
        }
        float u = (elapsed - 72f) / 148f;
        float bounce = easeOutBack(u, 1.35f);
        return 0.952f + 0.048f * bounce;
    }

    // ---- 1D Damped Harmonic Spring ----

    static final class Spring1D {
        float value;
        float velocity;
        float target;
        final float stiffness;
        final float damping;
        final float eps;
        boolean initialized;

        Spring1D(float stiffness, float damping, float eps) {
            this.stiffness = stiffness;
            this.damping = damping;
            this.eps = eps;
        }

        void setTarget(float t) {
            if (!initialized) {
                value = t;
                target = t;
                velocity = 0f;
                initialized = true;
            } else {
                target = t;
            }
        }

        void snap(float v) {
            value = v;
            target = v;
            velocity = 0f;
            initialized = true;
        }

        void impulse(float velDelta) {
            velocity += velDelta;
        }

        boolean step(float dt) {
            if (!initialized) return false;
            float diff = target - value;
            if (Math.abs(diff) <= eps && Math.abs(velocity) <= eps * 8f) {
                value = target;
                velocity = 0f;
                return false;
            }
            int subSteps = dt > 0.02f ? 2 : 1;
            float h = dt / subSteps;
            for (int i = 0; i < subSteps; i++) {
                float force = (target - value) * stiffness;
                float damp = velocity * damping;
                velocity += (force - damp) * h;
                value += velocity * h;
            }
            if (Math.abs(target - value) <= eps && Math.abs(velocity) <= eps * 8f) {
                value = target;
                velocity = 0f;
                return false;
            }
            return true;
        }
    }

    // ---- Elastic Sliding Highlight Strip (Horizontal Tabs / Vertical Sidebar) ----

    static final class ElasticPill {
        final Spring1D pos;
        final Spring1D size;
        final Spring1D alpha;

        ElasticPill(float stiffness, float damping) {
            this.pos = new Spring1D(stiffness, damping, 0.25f);
            this.size = new Spring1D(stiffness * 1.08f, damping * 1.05f, 0.25f);
            this.alpha = new Spring1D(320f, 34f, 0.004f);
        }

        void setTarget(float p, float s, float a) {
            pos.setTarget(p);
            size.setTarget(s);
            alpha.setTarget(a);
        }

        void snap(float p, float s, float a) {
            pos.snap(p);
            size.snap(s);
            alpha.snap(a);
        }

        boolean step(float dt) {
            boolean a = pos.step(dt);
            boolean b = size.step(dt);
            boolean c = alpha.step(dt);
            return a || b || c;
        }

        /**
         * Returns elastic stretch bounds [start, end, crossInset] along movement axis.
         * Leading edge pulls slightly ahead while trailing edge stretches behind, preserving volume!
         */
        void computeStretched(float[] out3, float maxStretch, float stretchFactor, float maxSqueeze) {
            float v = pos.velocity;
            float speed = Math.abs(v);
            float stretch = Math.min(maxStretch, speed * stretchFactor);
            float squeeze = Math.min(maxSqueeze, stretch * 0.22f);
            float dir = v >= 0f ? 1f : -1f;
            float start = pos.value;
            float end = pos.value + size.value;
            if (stretch > 0.2f) {
                if (dir > 0f) {
                    // Moving positive: trail stretches backward, lead stretches slightly forward
                    start -= stretch * 0.68f;
                    end += stretch * 0.32f;
                } else {
                    // Moving negative: trail stretches forward, lead stretches slightly backward
                    start -= stretch * 0.32f;
                    end += stretch * 0.68f;
                }
            }
            out3[0] = start;
            out3[1] = end;
            out3[2] = squeeze;
        }
    }

    // ---- Per-Item Smooth Hover Lift Tracker ----

    static final class FocusTracker {
        private static final class Entry {
            final Spring1D spring = new Spring1D(380f, 30f, 0.003f);
            boolean touched;
        }

        private final HashMap<String, Entry> map = new HashMap<>(64);

        float get(String key, boolean focused) {
            Entry e = map.get(key);
            if (e == null) {
                if (!focused) return 0f;
                e = new Entry();
                e.spring.snap(0f);
                map.put(key, e);
            }
            e.spring.setTarget(focused ? 1f : 0f);
            e.touched = true;
            return Math.max(0f, Math.min(1.08f, e.spring.value));
        }

        boolean stepAll(float dt) {
            boolean anyActive = false;
            Iterator<Map.Entry<String, Entry>> it = map.entrySet().iterator();
            while (it.hasNext()) {
                Entry e = it.next().getValue();
                if (!e.touched) {
                    e.spring.setTarget(0f);
                }
                e.touched = false;
                boolean moving = e.spring.step(dt);
                if (moving) {
                    anyActive = true;
                } else if (e.spring.value <= 0.002f && e.spring.target <= 0.002f) {
                    it.remove();
                }
            }
            return anyActive;
        }
    }

    // ---- Smooth Scroll + Scroll Reveal + Staggered Cascade State ----

    static final class ScrollRevealState {
        final Spring1D scrollSpring = new Spring1D(290f, 31f, 0.0025f);
        long cascadeStartMs = 0L;
        int lastScrollIdx = -1;
        int prevVisStart = -1;
        int prevVisEnd = -1;
        int lastDir = 1;
        private final HashMap<Integer, Long> revealStartMap = new HashMap<>(32);
        private final HashMap<Integer, Integer> revealDirMap = new HashMap<>(32);

        void triggerCascade(long nowMs, int initialScroll) {
            cascadeStartMs = nowMs;
            scrollSpring.snap(initialScroll);
            lastScrollIdx = initialScroll;
            prevVisStart = -1;
            prevVisEnd = -1;
            lastDir = 1;
            revealStartMap.clear();
            revealDirMap.clear();
        }

        void syncViewport(int scrollIdx, int visibleCount, long nowMs) {
            if (lastScrollIdx < 0) {
                scrollSpring.snap(scrollIdx);
                lastScrollIdx = scrollIdx;
                prevVisStart = scrollIdx;
                prevVisEnd = scrollIdx + visibleCount - 1;
                return;
            }
            int visEnd = scrollIdx + visibleCount - 1;
            if (scrollIdx != lastScrollIdx) {
                lastDir = scrollIdx > lastScrollIdx ? 1 : -1;
                scrollSpring.setTarget(scrollIdx);
                int newlyAdded = 0;
                for (int idx = scrollIdx; idx <= visEnd; idx++) {
                    if (idx < prevVisStart || idx > prevVisEnd) {
                        revealStartMap.put(idx, nowMs + newlyAdded * 24L);
                        revealDirMap.put(idx, lastDir);
                        newlyAdded++;
                    }
                }
                lastScrollIdx = scrollIdx;
                prevVisStart = scrollIdx;
                prevVisEnd = visEnd;
            } else if (prevVisStart < 0) {
                prevVisStart = scrollIdx;
                prevVisEnd = visEnd;
            }
        }

        boolean step(float dt, long nowMs) {
            boolean active = scrollSpring.step(dt);
            if (cascadeStartMs > 0L && nowMs - cascadeStartMs < 950L) {
                active = true;
            }
            if (!revealStartMap.isEmpty()) {
                Iterator<Map.Entry<Integer, Long>> it = revealStartMap.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<Integer, Long> e = it.next();
                    if (nowMs - e.getValue() > 360L) {
                        revealDirMap.remove(e.getKey());
                        it.remove();
                    } else {
                        active = true;
                    }
                }
            }
            return active;
        }

        /**
         * Computes combined [alpha, slideOffsetPx, scale] for an item during initial stagger OR scroll reveal.
         */
        void evaluate(int idx, int visibleSlot, long nowMs, float slideDistPx, int baseDelayMs, int staggerStepMs, float[] out3) {
            float cProg = 1f;
            if (cascadeStartMs > 0L) {
                long elapsed = nowMs - cascadeStartMs - baseDelayMs - Math.max(0, visibleSlot) * (long) staggerStepMs;
                if (elapsed < 300L) {
                    cProg = elapsed <= 0L ? 0f : easeOutCubic(elapsed / 300f);
                }
            }
            float rProg = 1f;
            int dir = 1;
            Long rStart = revealStartMap.get(idx);
            if (rStart != null) {
                long elapsed = nowMs - rStart;
                Integer d = revealDirMap.get(idx);
                dir = d == null ? 1 : d;
                if (elapsed < 280L) {
                    rProg = elapsed <= 0L ? 0f : easeOutCubic(elapsed / 280f);
                }
            }
            float prog = Math.min(cProg, rProg);
            int activeDir = (rProg < cProg) ? dir : 1;
            out3[0] = prog;
            out3[1] = (1f - prog) * slideDistPx * activeDir;
            out3[2] = 0.962f + 0.038f * prog;
        }
    }
}
