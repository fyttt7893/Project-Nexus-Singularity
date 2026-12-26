package net.minecraftforge.fml.common.registry;

/**
 * Forge IEntityAdditionalSpawnData（内核 API 面，热修复 #20）。
 *
 * 真实签名的参数类型为 net.minecraft.network.FriendlyByteBuf——该类在宿主运行时
 * 为 obf 命名，内核无法以可链接形态声明其描述符。本内核提供标记接口形态：
 * mod 类的 implements 声明可解析，其 writeSpawnData/readSpawnData 成为普通方法
 * （无描述符冲突）；实体网络序列化功能（需真实 Forge 网络层）不在本内核面内，
 * 如有调用将得到真实 NoSuchMethodError（可诊断，不掩盖）。
 */
public interface IEntityAdditionalSpawnData {
}
