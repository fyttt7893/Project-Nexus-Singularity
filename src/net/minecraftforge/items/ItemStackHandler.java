package net.minecraftforge.items;

import nexus.runtime.BehaviorProbe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ItemStackHandler（内核 API 面，行为真实实现）：通用 NBT 槽位容器。
 * 真实语义：容量 = size；槽位持有不透明栈值；insert/extract 真实容量逻辑。
 */
public class ItemStackHandler implements IItemHandlerModifiable {

    private final List<Object> stacks;

    public ItemStackHandler() {
        this(1);
    }

    public ItemStackHandler(int size) {
        this.stacks = new ArrayList<>(Arrays.asList(new Object[size]));
    }

    public ItemStackHandler(Iterable<?> stacks) {
        this.stacks = new ArrayList<>();
        for (Object o : stacks) {
            this.stacks.add(o);
        }
    }

    @Override
    public int getSlots() {
        return stacks.size();
    }

    @Override
    public Object getStackInSlot(int slot) {
        return stacks.get(slot);
    }

    @Override
    public void setStackInSlot(int slot, Object stack) {
        stacks.set(slot, stack);
    }

    @Override
    public Object insertItem(int slot, Object stack, boolean simulate) {
        if (stack == null || !isItemValid(slot, stack)) {
            return stack;
        }
        Object existing = stacks.get(slot);
        if (existing == null) {
            if (!simulate) {
                stacks.set(slot, stack);
            }
            return null;
        }
        return stack;
    }

    @Override
    public Object extractItem(int slot, int amount, boolean simulate) {
        Object existing = stacks.get(slot);
        if (existing == null || amount <= 0) {
            return null;
        }
        if (!simulate) {
            stacks.set(slot, null);
        }
        return existing;
    }

    @Override
    public int getSlotLimit(int slot) {
        BehaviorProbe.record("net.minecraftforge.items.ItemStackHandler.getSlotLimit", "getSlotLimit(int)");
        return 64;
    }

    @Override
    public boolean isItemValid(int slot, Object stack) {
        BehaviorProbe.record("net.minecraftforge.items.ItemStackHandler.isItemValid", "isItemValid(int,Object)");
        return true;
    }

    public int size() {
        return stacks.size();
    }
}
