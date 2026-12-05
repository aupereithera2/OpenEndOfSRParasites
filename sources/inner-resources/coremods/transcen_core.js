var ASMAPI = Java.type("net.minecraftforge.coremod.api.ASMAPI");
var Opcodes = Java.type("org.objectweb.asm.Opcodes");
var InsnList = Java.type("org.objectweb.asm.tree.InsnList");
var InsnNode = Java.type("org.objectweb.asm.tree.InsnNode");
var VarInsnNode = Java.type("org.objectweb.asm.tree.VarInsnNode");
var JumpInsnNode = Java.type("org.objectweb.asm.tree.JumpInsnNode");
var LabelNode = Java.type("org.objectweb.asm.tree.LabelNode");
var FrameNode = Java.type("org.objectweb.asm.tree.FrameNode");

var BANS_OWNER = "com/example/transcenmod/util/EntityBans";

function findModJar() {
    var File = Java.type("java.io.File");
    var System = Java.type("java.lang.System");
    var dirs = [];
    var command = String(System.getProperty("sun.java.command", ""));
    var parts = command.split(" ");
    for (var i = 0; i < parts.length - 1; i++) {
        if (parts[i] === "--gameDir") {
            dirs.push(parts[i + 1]);
        }
    }
    dirs.push(String(System.getProperty("user.dir", ".")));
    for (var d = 0; d < dirs.length; d++) {
        var mods = new File(dirs[d], "mods");
        if (!mods.isDirectory()) {
            continue;
        }
        var list = mods.listFiles();
        if (list == null) {
            continue;
        }
        for (var i = 0; i < list.length; i++) {
            var candidate = list[i];
            if (!candidate.getName().endsWith(".jar")) {
                continue;
            }
            var zip = null;
            try {
                zip = new (Java.type("java.util.zip.ZipFile"))(candidate);
                if (zip.getEntry("META-INF/allreturn_agent.jar") != null) {
                    return candidate;
                }
            } catch (ignored) {
            } finally {
                if (zip != null) {
                    zip.close();
                }
            }
        }
    }
    return null;
}

function loadAgentEarly() {
    var jar = findModJar();
    if (jar == null) {
        return;
    }
    var loader = new (Java.type("java.net.URLClassLoader"))(
        Java.to([jar.toURI().toURL()], "java.net.URL[]"),
        Java.type("java.lang.ClassLoader").getSystemClassLoader()
    );
    var self = loader.loadClass("com.example.transcenmod.allreturn.SelfAttach");
    self.getMethod("ensureAttachedEarly").invoke(null);
}

function prependGuard(methodNode, loadInsnsFn, helperName, helperDesc, returnMode) {
    var insns = methodNode.instructions;
    for (var node = insns.getFirst(); node != null; node = node.getNext()) {
        if (node.getOpcode() === Opcodes.INVOKESTATIC
                && BANS_OWNER.equals(node.owner)
                && helperName.equals(node.name)
                && helperDesc.equals(node.desc)) {
            return methodNode;
        }
    }

    var continueLabel = new LabelNode();
    var patch = new InsnList();
    loadInsnsFn(patch);
    patch.add(ASMAPI.buildMethodCall(BANS_OWNER, helperName, helperDesc, ASMAPI.MethodType.STATIC));
    patch.add(new JumpInsnNode(Opcodes.IFEQ, continueLabel));
    if (returnMode === "FALSE") {
        patch.add(new InsnNode(Opcodes.ICONST_0));
        patch.add(new InsnNode(Opcodes.IRETURN));
    } else if (returnMode === "TRUE") {
        patch.add(new InsnNode(Opcodes.ICONST_1));
        patch.add(new InsnNode(Opcodes.IRETURN));
    } else {
        patch.add(new InsnNode(Opcodes.RETURN));
    }
    patch.add(continueLabel);
    patch.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
    insns.insert(patch);
    return methodNode;
}

function makeObjectGuard(targetClass, methodName, methodDesc, varIndex, helperName, returnMode) {
    return {
        target: {
            type: "METHOD",
            class: targetClass,
            methodName: methodName,
            methodDesc: methodDesc
        },
        transformer: function(methodNode) {
            return prependGuard(
                methodNode,
                function(list) { list.add(new VarInsnNode(Opcodes.ALOAD, varIndex)); },
                helperName,
                "(Ljava/lang/Object;)Z",
                returnMode
            );
        }
    };
}

function makeSectionKeyGuard(targetClass, methodName, methodDesc) {
    return {
        target: {
            type: "METHOD",
            class: targetClass,
            methodName: methodName,
            methodDesc: methodDesc
        },
        transformer: function(methodNode) {
            return prependGuard(
                methodNode,
                function(list) {
                    list.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    list.add(new VarInsnNode(Opcodes.LLOAD, 1));
                },
                "shouldBlockSectionKeyRemoval",
                "(Ljava/lang/Object;J)Z",
                "VOID"
            );
        }
    };
}

function makeClientEntityRemovalGuard(targetClass, methodName, methodDesc) {
    return {
        target: {
            type: "METHOD",
            class: targetClass,
            methodName: methodName,
            methodDesc: methodDesc
        },
        transformer: function(methodNode) {
            return prependGuard(
                methodNode,
                function(list) {
                    list.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    list.add(new VarInsnNode(Opcodes.ILOAD, 1));
                },
                "shouldBlockClientEntityRemoval",
                "(Ljava/lang/Object;I)Z",
                "VOID"
            );
        }
    };
}

function initializeCoreMod() {
    try {
        loadAgentEarly();
    } catch (failure) {
        try {
            Java.type("java.lang.System").err.println(
                "[transcen] coremod could not load the agent early: " + failure
            );
        } catch (ignored) {
        }
    }

    var R = "Lnet/minecraft/world/entity/Entity$RemovalReason;";
    var E = "Lnet/minecraft/world/entity/Entity;";
    var EA = "Lnet/minecraft/world/level/entity/EntityAccess;";
    var ES = "Lnet/minecraft/world/level/entity/EntitySection;";

    var ENT = "net.minecraft.world.entity.Entity";
    var LIV = "net.minecraft.world.entity.LivingEntity";
    var CAP = "net.minecraftforge.common.capabilities.CapabilityProvider";
    var LOOKUP = "net.minecraft.world.level.entity.EntityLookup";
    var SEC = "net.minecraft.world.level.entity.EntitySection";
    var SEC_STORE = "net.minecraft.world.level.entity.EntitySectionStorage";
    var TICK_LIST = "net.minecraft.world.level.entity.EntityTickList";
    var CIMM = "net.minecraft.util.ClassInstanceMultiMap";
    var PESM = "net.minecraft.world.level.entity.PersistentEntitySectionManager";
    var PESM_CB = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback";
    var TESM = "net.minecraft.world.level.entity.TransientEntitySectionManager";
    var TESM_CB = "net.minecraft.world.level.entity.TransientEntitySectionManager$Callback";
    var SRV_CB = "net.minecraft.server.level.ServerLevel$EntityCallbacks";
    var CLI_CB = "net.minecraft.client.multiplayer.ClientLevel$EntityCallbacks";
    var CLI_LVL = "net.minecraft.client.multiplayer.ClientLevel";
    var SCC = "net.minecraft.server.level.ServerChunkCache";
    var CMAP = "net.minecraft.server.level.ChunkMap";
    var TRACKED = "net.minecraft.server.level.ChunkMap$TrackedEntity";

    return {
        "transcen_entity_setRemoved": makeObjectGuard(ENT, "m_142467_", "(" + R + ")V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_isRemoved": makeObjectGuard(ENT, "m_213877_", "()Z", 0, "shouldBlockRemoval", "FALSE"),
        "transcen_entity_isAlive": makeObjectGuard(ENT, "m_6084_", "()Z", 0, "shouldBlockRemoval", "TRUE"),
        "transcen_entity_remove": makeObjectGuard(ENT, "m_142687_", "(" + R + ")V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_discard": makeObjectGuard(ENT, "m_146870_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_kill": makeObjectGuard(ENT, "m_6074_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_onRemovedFromWorld": makeObjectGuard(ENT, "onRemovedFromWorld", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_onClientRemoval": makeObjectGuard(ENT, "m_142036_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_removeAfterDim": makeObjectGuard(ENT, "m_6089_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_entity_onBelowWorld": makeObjectGuard(ENT, "m_6088_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_living_kill": makeObjectGuard(LIV, "m_6074_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_living_remove": makeObjectGuard(LIV, "m_142687_", "(" + R + ")V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_living_isAlive": makeObjectGuard(LIV, "m_6084_", "()Z", 0, "shouldBlockRemoval", "TRUE"),
        "transcen_living_onBelowWorld": makeObjectGuard(LIV, "m_6088_", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_cap_invalidateCaps": makeObjectGuard(CAP, "invalidateCaps", "()V", 0, "shouldBlockRemoval", "VOID"),
        "transcen_lookup_remove": makeObjectGuard(LOOKUP, "m_156822_", "(" + EA + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_section_remove": makeObjectGuard(SEC, "m_188355_", "(" + EA + ")Z", 1, "shouldBlockRemoval", "FALSE"),
        "transcen_section_isEmpty": makeObjectGuard(SEC, "m_156833_", "()Z", 0, "shouldBlockSectionRemoval", "FALSE"),
        "transcen_sectionStorage_remove": makeSectionKeyGuard(SEC_STORE, "m_156897_", "(J)V"),
        "transcen_tickList_remove": makeObjectGuard(TICK_LIST, "m_156912_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_cimm_remove": makeObjectGuard(CIMM, "remove", "(Ljava/lang/Object;)Z", 1, "shouldBlockRemoval", "FALSE"),
        "transcen_pesm_stopTracking": makeObjectGuard(PESM, "m_157580_", "(" + EA + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_pesm_stopTicking": makeObjectGuard(PESM, "m_157570_", "(" + EA + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_pesm_unloadEntity": makeObjectGuard(PESM, "m_157585_", "(" + EA + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_pesm_removeSectionIfEmpty": makeObjectGuard(PESM, "m_157509_", "(J" + ES + ")V", 3, "shouldBlockSectionRemoval", "VOID"),
        "transcen_pesm_callback_onRemove": makeObjectGuard(PESM_CB, "m_142472_", "(" + R + ")V", 0, "shouldBlockCallbackRemoval", "VOID"),
        "transcen_tesm_removeSectionIfEmpty": makeObjectGuard(TESM, "m_157648_", "(J" + ES + ")V", 3, "shouldBlockSectionRemoval", "VOID"),
        "transcen_tesm_callback_onRemove": makeObjectGuard(TESM_CB, "m_142472_", "(" + R + ")V", 0, "shouldBlockCallbackRemoval", "VOID"),
        "transcen_srv_cb_onTrackingEnd": makeObjectGuard(SRV_CB, "m_141981_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_srv_cb_onTickingEnd": makeObjectGuard(SRV_CB, "m_141983_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_srv_cb_onDestroyed": makeObjectGuard(SRV_CB, "m_141986_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_cli_cb_onTrackingEnd": makeObjectGuard(CLI_CB, "m_141981_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_cli_cb_onTickingEnd": makeObjectGuard(CLI_CB, "m_141983_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_cli_cb_onDestroyed": makeObjectGuard(CLI_CB, "m_141986_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_clientLevel_removeEntity": makeClientEntityRemovalGuard(CLI_LVL, "m_171642_", "(I" + R + ")V"),
        "transcen_scc_removeEntity": makeObjectGuard(SCC, "m_8443_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_cmap_removeEntity": makeObjectGuard(CMAP, "m_140331_", "(" + E + ")V", 1, "shouldBlockRemoval", "VOID"),
        "transcen_tracked_broadcastRemoved": makeObjectGuard(TRACKED, "m_140482_", "()V", 0, "shouldBlockTrackedEntityRemoval", "VOID")
    };
}
