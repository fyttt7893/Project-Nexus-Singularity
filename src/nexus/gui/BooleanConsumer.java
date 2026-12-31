package nexus.gui;

/**
 * 布尔回调：接收一个 boolean 参数的简单函数式接口。
 *
 * <p>说明：任务契约原文写作 {@code java.util.function.BooleanConsumer}，
 * 但 JDK 标准库（含 JDK21）的 java.util.function 包并未提供该类型（只有
 * Int/Long/DoubleConsumer）。为保证零依赖独立编译（GUI 套件的验证命令不带
 * classpath），在自有包内定义同名义、同语义的函数式接口。</p>
 */
@FunctionalInterface
public interface BooleanConsumer {

    /**
     * 接收布尔值。
     *
     * @param value 新状态
     */
    void accept(boolean value);
}
