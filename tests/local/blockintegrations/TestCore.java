package local.blockintegrations;

import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;

import Vystorm.vystorm_core.API;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Vystorm Core for tests that run without a server. */
final class TestCore {
    private TestCore() {}

    static BlockIntegrations context() {
        return context(RETURNS_DEFAULTS);
    }

    static BlockIntegrations context(org.mockito.stubbing.Answer<?> defaults) {
        BlocksPlugin host = mock(BlocksPlugin.class);
        org.mockito.Mockito.when(host.isEnabled()).thenReturn(true);
        org.mockito.Mockito.when(host.getName()).thenReturn("BlockIntegrations");
        org.mockito.Mockito.when(host.namespace()).thenReturn("blockintegrations");
        BlockIntegrations context = mock(BlockIntegrations.class, defaults);
        org.mockito.Mockito.doReturn(host).when(context).host();
        return context;
    }

    /** A mocked plugin whose {@code core()} is {@link #api()}. */
    static BlockIntegrations plugin() {
        BlockIntegrations plugin = context();
        org.mockito.Mockito.when(plugin.core()).thenReturn(api());
        return plugin;
    }

    /**
     * A hub whose managers hand out Core's default parts ({@code api.compat().platform()}, {@code api.data().files()},
     * {@code api.area().regions()} ...); those delegate to Core's static classes, as on a server. Manager methods that
     * need a running Core answer like a plain mock. Tests stub single managers on top with {@code when(...)}.
     */
    static API api() {
        Map<Class<?>, Object> managers = new ConcurrentHashMap<>();
        return mock(API.class, call -> {
            Class<?> type = call.getMethod().getReturnType();
            if (!type.isInterface()) return RETURNS_DEFAULTS.answer(call);
            return managers.computeIfAbsent(type, manager -> mock(manager, CALLS_REAL_METHODS));
        });
    }
}
