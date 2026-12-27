// v6 FIX: interface form（真实 Forge 语义：IFluidHandler 是接口；
// Mekanism IExtendedFluidHandler extends 本类 -> v5 class 形态致
// IncompatibleClassChangeError "can not implement ... it is not an interface"）
package net.minecraftforge.fluids.capability;

public interface IFluidHandler {

    net.minecraftforge.fluids.FluidStack drain(int p0, net.minecraftforge.fluids.capability.IFluidHandler$FluidAction p1);

    net.minecraftforge.fluids.FluidStack drain(net.minecraftforge.fluids.FluidStack p0, net.minecraftforge.fluids.capability.IFluidHandler$FluidAction p1);

    int fill(net.minecraftforge.fluids.FluidStack p0, net.minecraftforge.fluids.capability.IFluidHandler$FluidAction p1);

    net.minecraftforge.fluids.FluidStack getFluidInTank(int p0);

    int getTankCapacity(int p0);

    int getTanks();

    boolean isFluidValid(int p0, net.minecraftforge.fluids.FluidStack p1);
}
