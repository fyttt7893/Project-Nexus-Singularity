package net.minecraftforge.util;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * LazyOptional（内核 API 面，行为真实实现）：惰性可选值封装。
 * 与真实 Forge 语义一致：cast/map/lazyMap/ifPresent/resolve 或抛异常；
 * invalidation 触发监听器。
 */
public final class LazyOptional<T> {

    private final Supplier<T> supplier;
    private T cached;
    private boolean resolved;
    private boolean valid = true;
    private final java.util.List<Runnable> invalidationListeners = new java.util.ArrayList<>();

    private LazyOptional(Supplier<T> supplier) {
        this.supplier = supplier;
    }

    public static <T> LazyOptional<T> of(Supplier<T> supplier) {
        return new LazyOptional<>(supplier);
    }

    public static <T> LazyOptional<T> ofNullable(T value) {
        return new LazyOptional<>(() -> value);
    }

    public static <T> LazyOptional<T> empty() {
        return new LazyOptional<>(null);
    }

    public <A> LazyOptional<A> cast() {
        return (LazyOptional<A>) this;
    }

    public T orElse(T other) {
        return isPresent() ? getUnchecked() : other;
    }

    public T orElseGet(Supplier<? extends T> other) {
        return isPresent() ? getUnchecked() : other.get();
    }

    public <X extends Throwable> T orElseThrow(Supplier<? extends X> exceptionSupplier)
            throws X {
        if (isPresent()) {
            return getUnchecked();
        }
        throw exceptionSupplier.get();
    }

    public <U> LazyOptional<U> lazyMap(Function<? super T, ? extends U> mapper) {
        return new LazyOptional<>(() -> isPresent() ? mapper.apply(getUnchecked()) : null);
    }

    public <U> LazyOptional<U> map(Function<? super T, ? extends U> mapper) {
        return lazyMap(mapper);
    }

    public LazyOptional<T> filter(Predicate<? super T> predicate) {
        return new LazyOptional<>(() -> isPresent()
                && predicate.test(getUnchecked()) ? getUnchecked() : null);
    }

    public void ifPresent(Consumer<? super T> consumer) {
        if (isPresent()) {
            consumer.accept(getUnchecked());
        }
    }

    public void ifPresentOrElse(Consumer<? super T> consumer, Runnable elseAction) {
        if (isPresent()) {
            consumer.accept(getUnchecked());
        } else {
            elseAction.run();
        }
    }

    public boolean isPresent() {
        if (!valid) {
            return false;
        }
        if (resolved) {
            return cached != null;
        }
        if (supplier == null) {
            return false;
        }
        cached = supplier.get();
        resolved = true;
        return cached != null;
    }

    public T resolve() {
        return isPresent() ? getUnchecked() : null;
    }

    private T getUnchecked() {
        isPresent();
        return cached;
    }

    /** 失效（真实语义：触发全部失效监听器）。 */
    public void invalidate() {
        valid = false;
        cached = null;
        resolved = true;
        synchronized (invalidationListeners) {
            for (Runnable r : new java.util.ArrayList<>(invalidationListeners)) {
                try {
                    r.run();
                } catch (Throwable ignored) {
                    // 监听器异常不阻断失效链（与真实 Forge 一致）
                }
            }
        }
    }

    public void addListener(Runnable listener) {
        synchronized (invalidationListeners) {
            invalidationListeners.add(listener);
        }
    }
}
