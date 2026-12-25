package com.buuz135.simpleclaims.claim.party;

import com.buuz135.simpleclaims.Main;
import com.buuz135.simpleclaims.config.SimpleClaimsConfig;
import com.hypixel.hytale.server.core.util.Config;
import dev.unnm3d.codeclib.config.CodecFactory;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyInfoTest {

    @Test
    void permissionsCanBeToggledWhileThePartyIsBeingSaved() {
        Main.CONFIG = Config.preloadedConfig(Path.of("."), "SimpleClaims", CodecFactory.createClassCodec(SimpleClaimsConfig.class), new SimpleClaimsConfig());
        var party = new PartyInfo();
        var member = UUID.randomUUID();
        var permissions = Set.of("place", "break", "interact", "invite");
        for (String permission : permissions) party.setPermission(member, permission, true);

        // Same iteration as DatabaseManager.saveParty, with a toggle from the GUI in the middle of it
        var saved = new HashSet<String>();
        for (Map.Entry<UUID, Map<String, Boolean>> entry : party.getPermissionOverrides().entrySet()) {
            for (Map.Entry<String, Boolean> permission : entry.getValue().entrySet()) {
                saved.add(permission.getKey());
                party.setPermission(member, "chest", false);
            }
        }

        assertTrue(saved.containsAll(permissions));
        assertEquals(false, party.getPermissionOverrides().get(member).get("chest"));
    }
}
