package net.minecraft;

// SA-7.1（Round 7）形态修正 #3（SA-6.15 诊断清单 #3）：生成桩 `class ReportedException`（extends Object），
// 真实 1.21.1（javap z + mappings）：class z extends RuntimeException {
//   ReportException(CrashReport); CrashReport getReport(); Throwable getCause(); String getMessage(); }
// 影响：ThemeHelper.apply @126 athrow 需 Throwable 子类。修正：extends RuntimeException，真实承载 report；
// 删除生成器多出的无参构造器（src 树与 Jade 308 类均无引用）。
public class ReportedException extends RuntimeException {

    private final net.minecraft.CrashReport report;

    public ReportedException(net.minecraft.CrashReport p0) {
        // 真实：super(report.getTitle())。桩 CrashReport 无 getTitle()，退化为 CrashReport 的字符串形态。
        super(String.valueOf(p0));
        this.report = p0;
    }

    public net.minecraft.CrashReport getReport() {
        return this.report;
    }

    @Override
    public java.lang.Throwable getCause() {
        // 真实：report.getCause()（CrashReport 所包装的原始异常）。桩 CrashReport 无 getCause() → 保持 Throwable 语义。
        return super.getCause();
    }

    @Override
    public java.lang.String getMessage() {
        // 真实：report.getDetails()（完整崩溃报告文本）。桩 CrashReport 无 getDetails() → 保持构造时传入的报告标题串。
        return super.getMessage();
    }
}
