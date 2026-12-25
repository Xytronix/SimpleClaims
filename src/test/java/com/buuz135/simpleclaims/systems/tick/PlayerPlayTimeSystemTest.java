package com.buuz135.simpleclaims.systems.tick;

import com.buuz135.simpleclaims.Main;
import com.buuz135.simpleclaims.claim.party.PartyInfo;
import com.buuz135.simpleclaims.claim.party.PartyOverride;
import com.buuz135.simpleclaims.claim.party.PartyOverrides;
import com.buuz135.simpleclaims.config.SimpleClaimsConfig;
import com.buuz135.simpleclaims.util.FileUtils;
import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.permissions.provider.PermissionProvider;
import com.hypixel.hytale.server.core.util.Config;
import dev.unnm3d.codeclib.config.CodecFactory;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextManager;
import net.luckperms.api.event.EventBus;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.query.QueryOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerPlayTimeSystemTest {

    private static final float TARGET = 3600;
    private static final int CONFIG_MAX = 100;
    private static CompletableFuture<User> offlineUser;

    @TempDir
    static Path directory;

    @BeforeEach
    void installLuckPerms() throws Exception {
        if (Options.getOptionSet() == null) Options.parse(new String[]{"--universe", directory.toString()});
        FileUtils.MAIN_PATH = directory.toString();
        FileUtils.DATABASE_PATH = directory.resolve("SimpleClaims.db").toString();

        offlineUser = new CompletableFuture<>();
        var queryOptions = fake(QueryOptions.Builder.class, Map.of());
        var userManager = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{UserManager.class},
                (proxy, method, args) -> method.getName().equals("loadUser") ? offlineUser : null);
        var register = LuckPermsProvider.class.getDeclaredMethod("register", LuckPerms.class);
        register.setAccessible(true);
        register.invoke(null, fake(LuckPerms.class, Map.of(
                "getEventBus", fake(EventBus.class, Map.of()),
                "getUserManager", userManager,
                "getContextManager", fake(ContextManager.class, Map.of("queryOptionsBuilder", queryOptions)))));

        // The module constructor needs a running server, only its provider list is used
        var unsafe = Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        var module = ((Unsafe) unsafe.get(null)).allocateInstance(PermissionsModule.class);
        field("providers").set(module, List.of(fake(PermissionProvider.class, Map.of("getName", "LuckPerms"))));
        field("instance").set(null, module);
    }

    @AfterEach
    void removePermissionsModule() throws Exception {
        field("instance").set(null, null);
    }

    @Test
    void bonusEarnedWhileAMemberIsLoadingIsGrantedLater() throws Exception {
        var party = party(true, CONFIG_MAX);

        assertEquals(TARGET, PlayerPlayTimeSystem.earnBonusChunks(party, TARGET, TARGET));
        assertEquals(CONFIG_MAX, party.getBonusChunks());
        assertEquals(TARGET + 60, PlayerPlayTimeSystem.earnBonusChunks(party, TARGET + 60, TARGET));

        finishLoading(500);

        assertEquals(60, PlayerPlayTimeSystem.earnBonusChunks(party, TARGET + 60, TARGET));
        assertEquals(CONFIG_MAX + 1, party.getBonusChunks());
    }

    @Test
    void playTimeIsStillSpentAtTheRealCap() throws Exception {
        var party = party(true, 500);
        assertFalse(party.isBonusLimitResolved());
        finishLoading(500);

        assertEquals(0, PlayerPlayTimeSystem.earnBonusChunks(party, TARGET, TARGET));
        assertEquals(500, party.getBonusChunks());
    }

    @Test
    void unscaledLimitDoesNotWaitForPermissions() throws Exception {
        var party = party(false, 0);

        assertTrue(party.isBonusLimitResolved());
        assertEquals(0, PlayerPlayTimeSystem.earnBonusChunks(party, TARGET, TARGET));
        assertEquals(1, party.getBonusChunks());
    }

    /** A party of one player with a base override, which makes the claim limit known but not the bonus limit. */
    private static PartyInfo party(boolean scaled, int bonus) throws Exception {
        var config = new SimpleClaimsConfig();
        var scale = SimpleClaimsConfig.class.getDeclaredField("ScaleClaimLimitByMembers");
        scale.setAccessible(true);
        scale.set(config, scaled);
        Main.CONFIG = Config.preloadedConfig(directory, "SimpleClaims", CodecFactory.createClassCodec(SimpleClaimsConfig.class), config);

        var party = new PartyInfo(UUID.randomUUID(), UUID.randomUUID(), "", "", new UUID[0], 0);
        party.setOverride(new PartyOverride(PartyOverrides.CLAIM_CHUNK_BASE, new PartyOverride.PartyOverrideValue("integer", 10)));
        party.setOverride(new PartyOverride(PartyOverrides.BONUS_CLAIM_CHUNKS, new PartyOverride.PartyOverrideValue("integer", bonus)));
        return party;
    }

    private static void finishLoading(int maxAddChunkAmount) {
        var node = fake(PermissionNode.class, Map.of("getPermission", "simpleclaims.admin.max_add_chunk_amount." + maxAddChunkAmount));
        offlineUser.complete(fake(User.class, Map.of("getNodes", List.of(node), "getInheritedGroups", List.of())));
    }

    private static Field field(String name) throws Exception {
        var field = PermissionsModule.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T fake(Class<T> type, Map<String, Object> results) {
        return type.cast(Proxy.newProxyInstance(PlayerPlayTimeSystemTest.class.getClassLoader(), new Class[]{type},
                (proxy, method, args) -> results.get(method.getName())));
    }
}
