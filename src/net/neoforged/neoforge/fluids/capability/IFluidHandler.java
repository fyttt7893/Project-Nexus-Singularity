// v6 FIX: interface form（真实 NeoForge 语义：IFluidHandler 是接口）
package net.neoforged.neoforge.fluids.capability;

public interface IFluidHandler {

    net.neoforged.neoforge.fluids.FluidStack drain(int p0, net.neoforged.neoforge.fluids.capability.IFluidHandler$FluidAction p1);

    net.neoforged.neoforge.fluids.FluidStack drain(net.neoforged.neoforge.fluids.FluidStack p0, net.neoforged.neoforge.fluids.capability.IFluidHandler$FluidAction p1);

    int fill(net.neoforged.neoforge.fluids.FluidStack p0, net.neoforged.neoforge.fluids.capability.IFluidHandler$FluidAction p1);

    net.neoforged.neoforge.fluids.FluidStack getFluidInTank(int p0);

    int getTankCapacity(int p0);

    int getTanks();

    boolean isFluidValid(int p0, net.neoforged.neoforge.fluids.FluidStack p1);
}
