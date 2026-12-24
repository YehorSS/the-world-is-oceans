package fleet;

import com.mojang.brigadier.arguments.*;
import java.util.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Multiplayer ship co-ownership, crew permissions and /ship command for LAN / Radmin co-op. */
final class ShipAccess {
    static final int NONE = 0, CREW = 1, CO_OWNER = 2, OWNER = 3;

    static void setup() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) -> {
            dispatcher.register(Commands.literal("ship")
                .then(Commands.literal("invite")
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> invite(ctx.getSource().getPlayerOrException(),
                            EntityArgument.getPlayer(ctx, "player"), CO_OWNER))
                        .then(Commands.argument("role", StringArgumentType.word())
                            .executes(ctx -> {
                                String r = StringArgumentType.getString(ctx, "role").toLowerCase(Locale.ROOT);
                                int level = r.startsWith("crew") || r.startsWith("мат") ? CREW : CO_OWNER;
                                return invite(ctx.getSource().getPlayerOrException(),
                                    EntityArgument.getPlayer(ctx, "player"), level);
                            }))))
                .then(Commands.literal("kick")
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> kick(ctx.getSource().getPlayerOrException(),
                            EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("public")
                    .then(Commands.argument("enabled", BoolArgumentType.bool())
                        .executes(ctx -> setPublic(ctx.getSource().getPlayerOrException(),
                            BoolArgumentType.getBool(ctx, "enabled")))))
                .then(Commands.literal("autofire")
                    .then(Commands.argument("enabled", BoolArgumentType.bool())
                        .executes(ctx -> setAutoFire(ctx.getSource().getPlayerOrException(),
                            BoolArgumentType.getBool(ctx, "enabled")))))
                .then(Commands.literal("steam")
                    .then(Commands.argument("order", StringArgumentType.word())
                        .executes(ctx -> setSteamOrder(ctx.getSource().getPlayerOrException(),
                            StringArgumentType.getString(ctx, "order")))))
                .then(Commands.literal("info")
                    .executes(ctx -> info(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("kraken")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .executes(ctx -> summonKraken(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("pay")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 100000))
                            .executes(ctx -> pay(ctx.getSource().getPlayerOrException(),
                                EntityArgument.getPlayer(ctx, "player"),
                                IntegerArgumentType.getInteger(ctx, "amount")))))));

            dispatcher.register(Commands.literal("crowns")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("amount", IntegerArgumentType.integer(-1000000, 1000000))
                    .executes(ctx -> grantCrowns(ctx.getSource(), ctx.getSource().getPlayerOrException(),
                        IntegerArgumentType.getInteger(ctx, "amount"), false)))
                .then(Commands.argument("player", EntityArgument.player())
                    .then(Commands.argument("amount", IntegerArgumentType.integer(-1000000, 1000000))
                        .executes(ctx -> grantCrowns(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                            IntegerArgumentType.getInteger(ctx, "amount"), false))))
                .then(Commands.literal("set")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", IntegerArgumentType.integer(0, 1000000))
                            .executes(ctx -> grantCrowns(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                                IntegerArgumentType.getInteger(ctx, "amount"), true))))));
        });
    }

    static Ship nearestOwned(ServerPlayer player) {
        Ship target = player.getVehicle() instanceof Ship v && v.ownedBy(player) ? v : Course.aboard(player);
        if (target != null && !target.ownedBy(player)) target = null;
        if (target == null) {
            target = player.level().getEntitiesOfClass(Ship.class, player.getBoundingBox().inflate(32),
                    s -> s.isAlive() && !s.parts.isEmpty() && s.ownedBy(player))
                .stream().min(Comparator.comparingDouble(s -> s.distanceToSqr(player))).orElse(null);
        }
        return target;
    }

    static Ship nearestUsable(ServerPlayer player) {
        Ship target = player.getVehicle() instanceof Ship v && v.canUse(player) ? v : Course.aboard(player);
        if (target != null && !target.canUse(player)) target = null;
        if (target == null) {
            target = player.level().getEntitiesOfClass(Ship.class, player.getBoundingBox().inflate(32),
                    s -> s.isAlive() && !s.parts.isEmpty() && s.canUse(player))
                .stream().min(Comparator.comparingDouble(s -> s.distanceToSqr(player))).orElse(null);
        }
        return target;
    }

    static int invite(ServerPlayer owner, ServerPlayer friend, int level) {
        Ship ship = nearestOwned(owner);
        if (ship == null) { Helm.fail(owner, "noShipNearby"); return 0; }
        if (friend.getUUID().equals(owner.getUUID())) { Helm.fail(owner, "changed"); return 0; }
        ship.members.put(friend.getStringUUID(), Math.clamp(level, CREW, CO_OWNER));
        var roleText = Component.translatable(level >= CO_OWNER ? "fleet.accessCoOwner" : "fleet.accessCrew");
        owner.sendSystemMessage(Component.translatable("fleet.shipInvited",
            friend.getDisplayName(), ship.number(), roleText));
        friend.sendSystemMessage(Component.translatable("fleet.shipInvitedTarget",
            owner.getDisplayName(), ship.number(), roleText));
        return 1;
    }

    static int kick(ServerPlayer owner, ServerPlayer friend) {
        Ship ship = nearestOwned(owner);
        if (ship == null) { Helm.fail(owner, "noShipNearby"); return 0; }
        if (ship.members.remove(friend.getStringUUID()) == null) return 0;
        owner.sendSystemMessage(Component.translatable("fleet.shipKicked",
            friend.getDisplayName(), ship.number()));
        friend.sendSystemMessage(Component.translatable("fleet.shipKickedTarget", ship.number()));
        return 1;
    }

    static int setPublic(ServerPlayer owner, boolean enabled) {
        Ship ship = nearestOwned(owner);
        if (ship == null) { Helm.fail(owner, "noShipNearby"); return 0; }
        ship.publicAccess = enabled;
        owner.sendSystemMessage(Component.translatable(enabled ? "fleet.shipPublicOn" : "fleet.shipPublicOff",
            ship.number()));
        return 1;
    }

    static int setAutoFire(ServerPlayer player, boolean enabled) {
        Ship ship = nearestUsable(player);
        if (ship == null || !ship.canBuild(player)) { Helm.fail(player, "noShipNearby"); return 0; }
        ship.autoFire = enabled;
        player.sendSystemMessage(Component.translatable(enabled ? "fleet.autoFireOn" : "fleet.autoFireOff", ship.number()));
        return 1;
    }

    static int setSteamOrder(ServerPlayer player, String raw) {
        Ship ship = nearestUsable(player);
        if (ship == null) { Helm.fail(player, "noShipNearby"); return 0; }
        if (!ship.powertrain.hasAnyPower()) { Helm.fail(player, "needBoiler"); return 0; }
        String s = raw.toLowerCase(Locale.ROOT);
        int ord = switch (s) {
            case "rev", "reverse", "back", "назад", "-1" -> -1;
            case "slow", "малый", "1" -> 1;
            case "half", "средний", "2" -> 2;
            case "full", "полный", "3" -> 3;
            case "flank", "форсаж", "4" -> 4;
            default -> 0;
        };
        ship.setTelegraph(ord);
        player.sendSystemMessage(Component.translatable("fleet.telegraphSet",
            Component.translatable("fleet.telegraph." + ord), ship.steamPressure(), ship.steamTicks / 20));
        return 1;
    }

    static int info(ServerPlayer player) {
        Ship ship = nearestUsable(player);
        if (ship == null) { Helm.fail(player, "noShipNearby"); return 0; }
        player.sendSystemMessage(Component.translatable("fleet.shipInfoHeader",
            ship.number(), ship.crew.size(), Crew.MAX_CREW,
            Component.translatable(ship.publicAccess ? "fleet.yes" : "fleet.no")));
        for (var m : ship.crew) {
            player.sendSystemMessage(Component.literal("  • " + m.summaryLine() + " — ")
                .append(Component.translatable(m.duty.key())));
        }
        return 1;
    }

    static int pay(ServerPlayer sender, ServerPlayer target, int amount) {
        if (sender.getUUID().equals(target.getUUID())) return 0;
        if (!Wallet.change(sender, -amount)) { Helm.fail(sender, "payment"); return 0; }
        Wallet.change(target, amount);
        sender.sendSystemMessage(Component.translatable("fleet.paidFriend", amount, target.getDisplayName()));
        target.sendSystemMessage(Component.translatable("fleet.receivedFriend", amount, sender.getDisplayName()));
        return 1;
    }

    static int summonKraken(ServerPlayer player) {
        Ship ship = nearestUsable(player);
        if (ship == null) { Helm.fail(player, "noShipNearby"); return 0; }
        return SeaMonsters.spawnKraken(player.level(), ship);
    }

    static int grantCrowns(net.minecraft.commands.CommandSourceStack source, ServerPlayer target, int amount, boolean setExact) {
        long delta = setExact ? (amount - Wallet.balance(target)) : amount;
        if (delta != 0) Wallet.change(target, delta);
        long total = Wallet.balance(target);
        source.sendSuccess(() -> Component.translatable("fleet.crownsGranted", target.getDisplayName(), total), true);
        if (source.getEntity() != target) {
            target.sendSystemMessage(Component.translatable("fleet.crownsBalance", total));
        }
        return 1;
    }
}
