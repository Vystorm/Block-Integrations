package local.blockintegrations;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import Vystorm.vystorm_core.compat.dialog.DialogButton;

import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** Web page and admin dashboard hooks of {@link BlockIntegrations}. Server thread only. */
final class BlockWebParts {
    private final BlockIntegrations b;

    BlockWebParts(BlockIntegrations b) { this.b = b; }

    /**
     * {@code /vadmin} module {@code blocks}: replaces Core's built-in catalog entry (status only) with the full list of
     * admin sub-commands. Core runs them as the clicking admin and confirms the mutating ones.
     */
    void registerAdminModule() {
        try {
            b.core.admin().register(b.host(), new Vystorm.vystorm_core._uiMethods.admin.AdminModule("blocks", b.lang.ref("admin.title"), b.getName(),
                    "blockintegrations", BlockIntegrations.ADMIN_PERMISSION, "blockintegrations menu", java.util.List.of(
                    adminAction("status", "admin.status", "status", "", "", false),
                    adminAction("towers-all", "admin.towers-all", "towers list", "", "", false),
                    adminAction("towers-of", "admin.towers-of", "towers list", "<player>", "Steve", false),
                    adminAction("towers-near", "admin.towers-near", "towers near", "", "", false),
                    adminAction("tower-remove", "admin.tower-remove", "towers remove", "", "", true),
                    adminAction("reload", "admin.reload", "reload", "", "", true))));
        } catch (RuntimeException failure) {
            DebugMessages.high("[BlockIntegrations/Admin] Admin dashboard module could not be registered", failure);
        }
    }

    private Vystorm.vystorm_core._uiMethods.admin.AdminAction adminAction(String id, String labelKey, String fixed, String hint,
                                                                           String example, boolean mutating) {
        return new Vystorm.vystorm_core._uiMethods.admin.AdminAction(id, b.lang.ref(labelKey), BlockIntegrations.ADMIN_PERMISSION, fixed, hint, example, mutating);
    }

    /** Registers the web module. */
    void registerWeb() {
        try {
            b.web = BlocksWeb.register(b);
        } catch (RuntimeException failure) {
            b.web = null;
            DebugMessages.high("[BlockIntegrations/Web] Web page could not be registered", failure);
        }
    }

    /** Owner's structures changed (upgrade, build, removal, loot, …): open web pages refresh. No-op without web. */
    void structuresChanged(UUID owner) {
        if (b.web != null && owner != null) b.web.changed(owner);
        if (b.client != null && owner != null) b.client.changed(owner);
    }

    boolean webAvailable() {
        return b.web != null && b.web.available();
    }

    /** "Open in web" for dialogs: only shown while Core's web platform runs. */
    void addWebButton(List<DialogButton> buttons, Player player, String subPath) {
        if (!b.webAvailable() || b.lang == null) return;
        buttons.add(new DialogButton(b.lang.component(player, "web.button.label"), b.lang.component(player, "web.button.tooltip"),
                (p, r) -> b.openWeb(p, subPath)));
    }

    void openWeb(Player player, String subPath) {
        if (b.web != null) b.web.open(player, subPath);
        else b.lang.send(player, "web.unavailable");
    }
}
