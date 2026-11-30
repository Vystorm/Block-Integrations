package local.blockintegrations;

import org.bukkit.entity.EntityType;

/** Which mobs count as hostile or as animals for the mega torch and the loader's player mode (2.51.0). */
final class MobKinds {
    private MobKinds() {
    }

    /** Monsters, slimes, ghasts, phantoms, shulkers, hoglins ... (Bukkit's Enemy marker). */
    static boolean hostile(EntityType type) {
        Class<?> entityClass = type == null ? null : type.getEntityClass();
        return entityClass != null && org.bukkit.entity.Enemy.class.isAssignableFrom(entityClass);
    }

    static boolean animal(EntityType type) {
        Class<?> entityClass = type == null ? null : type.getEntityClass();
        return entityClass != null && (org.bukkit.entity.Animals.class.isAssignableFrom(entityClass)
                || org.bukkit.entity.WaterMob.class.isAssignableFrom(entityClass));
    }
}
