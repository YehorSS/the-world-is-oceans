package fleet;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import java.util.function.Function;

public class Fleet implements ModInitializer {
    static EntityType<Ship> ship;
    static EntityType<HarborNpc> harborNpc;
    static EntityType<Crew.Sailor> crewNpc;
    static EntityType<Cannonball> cannonballEntity;
    static Helm wheel;
    static Port port;
    static Block mast, gaffMast, sail, studdingSail, bermudaSail, gaffSail, staysail, jibSail, lateenSail, lugSail, spritSail, spinnakerSail, stormSail, junkSail, crabClawSail,
        spire, winch, rail, gallery, shroud, pump, harborSign, bollard, anchor, cannon, longCannon, heavyMortar, rudder, cutwater, figurehead;
    static Item cannonball, chainShot, heavyShell, leadShot, swiftShot, heavySlug,
        ironReflexSight, tacticalScope, sniperScope, suppressor,
        flintlockPistol, navalMusket, sniperMusket, blunderbuss, cutlass, rapier,
        captainCoat, pirateCoat, sailorCoat, seaPearl, ancientDoubloon, seaAmber, royalCharter, sailorGuide;
    static Runnable openGuideClient = () -> {};

    private static <T extends Item> T item(String name, Function<Item.Properties, T> factory) {
        var key = ResourceKey.create(Registries.ITEM, id(name));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
    }

    private static <T extends Block> T block(String name, Function<BlockBehaviour.Properties, T> factory) {
        var key = ResourceKey.create(Registries.BLOCK, id(name));
        T block = factory.apply(BlockBehaviour.Properties.of().setId(key).strength(1.5f)
            .sound(SoundType.WOOD).noOcclusion());
        Registry.register(BuiltInRegistries.BLOCK, key, block);
        var itemKey = ResourceKey.create(Registries.ITEM, id(name));
        Registry.register(BuiltInRegistries.ITEM, itemKey,
            new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        return block;
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("tidal_fleet", path);
    }

    @Override public void onInitialize() {
        HullData.register();
        DeckActions.setup();
        DeckStep.setup();
        Course.setup();
        var npcKey=ResourceKey.create(Registries.ENTITY_TYPE,id("harbor_npc"));
        harborNpc=Registry.register(BuiltInRegistries.ENTITY_TYPE,npcKey,
            EntityType.Builder.<HarborNpc>of(HarborNpc::new,MobCategory.MISC)
                .sized(.6f,1.85f).eyeHeight(1.63f).clientTrackingRange(5).noLootTable().noSummon().build(npcKey));
        net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry.register(harborNpc,
            Mob.createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,24)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,.25));
        var crewKey=ResourceKey.create(Registries.ENTITY_TYPE,id("crew_member"));
        crewNpc=Registry.register(BuiltInRegistries.ENTITY_TYPE,crewKey,
            EntityType.Builder.<Crew.Sailor>of(Crew.Sailor::new,MobCategory.MISC)
                .sized(.6f,1.85f).eyeHeight(1.63f).clientTrackingRange(16).updateInterval(2)
                .noLootTable().noSummon().noSave().fireImmune().build(crewKey));
        net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry.register(crewNpc,
            Mob.createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,24)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,.25));
        var key = ResourceKey.create(Registries.ENTITY_TYPE, id("ship"));
        ship = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
            EntityType.Builder.<Ship>of(Ship::new, MobCategory.MISC)
                .sized(1.05f, 1.1f).clientTrackingRange(24).updateInterval(1).noLootTable().noSummon().build(key));
        var ballKey = ResourceKey.create(Registries.ENTITY_TYPE, id("cannonball"));
        cannonballEntity = Registry.register(BuiltInRegistries.ENTITY_TYPE, ballKey,
            EntityType.Builder.<Cannonball>of(Cannonball::new, MobCategory.MISC)
                .sized(0.42f, 0.42f).clientTrackingRange(24).updateInterval(1).noLootTable().build(ballKey));
        wheel = block("helm", Helm::new);
        winch=block("winch",Furniture::new);
        rail=block("rail",Rail::new);
        gallery=block("gallery",Furniture::new);
        shroud=block("shroud",props -> new Furniture(props.noCollision()));
        pump=block("pump",Pump::new);
        harborSign=block("harbor_sign",props -> new Furniture(props.noCollision()));
        bollard=block("bollard",Furniture::new);
        anchor=block("anchor",Furniture::new);
        rudder=block("rudder",Rudder::new);
        cutwater=block("cutwater",props -> new Furniture(props.strength(3.0f, 8.0f)));
        figurehead=block("figurehead",props -> new Furniture(props.strength(2.5f, 6.0f)));
        cannon=block("cannon",props -> new Cannon(props.strength(3.0f).sound(SoundType.METAL)));
        longCannon=block("long_cannon",props -> new Cannon(props.strength(3.5f).sound(SoundType.METAL), 4.55, 0.004, 1.15, 1.15, 28));
        heavyMortar=block("heavy_mortar",props -> new Cannon(props.strength(4.0f).sound(SoundType.METAL), 2.50, 0.016, 1.75, 1.70, 44));
        cannonball = item("cannonball", props -> new Item(props.stacksTo(16)));
        chainShot = item("chain_shot", props -> new Item(props.stacksTo(16)));
        heavyShell = item("heavy_shell", props -> new Item(props.stacksTo(16)));
        leadShot = item("lead_shot", props -> new Item(props.stacksTo(64)));
        swiftShot = item("swift_shot", props -> new Item(props.stacksTo(64)));
        heavySlug = item("heavy_slug", props -> new Item(props.stacksTo(64)));
        ironReflexSight = item("iron_reflex_sight", props -> new Item(props.stacksTo(16)));
        tacticalScope = item("tactical_scope", props -> new Item(props.stacksTo(16)));
        sniperScope = item("sniper_scope", props -> new Item(props.stacksTo(16)));
        suppressor = item("suppressor", props -> new Item(props.stacksTo(16)));
        flintlockPistol = item("flintlock_pistol", props -> new Firearms.FirearmItem(
            props.durability(240), Ballistics.LEAD_SHOT, 1, 2.75, 0.024, 9.5f, 22, 0.07, 1.55f,
            0.82f, 0.28, -0.34f, 0.14f, 0.12f, -0.125f, false));
        navalMusket = item("naval_musket", props -> new Firearms.FirearmItem(
            props.durability(300), Ballistics.LEAD_SHOT, 1, 3.65, 0.012, 14.5f, 40, 0.13, 1.20f,
            0.68f, 0.18, -0.36f, 0.15f, 0.18f, -0.888f, false));
        sniperMusket = item("sniper_musket", props -> new Firearms.FirearmItem(
            props.durability(320), Ballistics.LEAD_SHOT, 1, 4.35, 0.016, 19.0f, 54, 0.16, 1.05f,
            0.44f, 0.06, -0.36f, 0.11f, 0.24f, -1.000f, true));
        blunderbuss = item("blunderbuss", props -> new Firearms.FirearmItem(
            props.durability(260), Ballistics.GRAPESHOT, 7, 2.15, 0.11, 3.8f, 48, 0.22, 0.92f,
            0.85f, 0.68, -0.34f, 0.14f, 0.16f, -0.588f, false));
        cutlass = item("cutlass", props -> new Item(props.durability(420).attributes(
            net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, 7.5,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, -2.2,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .build())));
        rapier = item("rapier", props -> new Item(props.durability(360).attributes(
            net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, 5.5,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, -1.6,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ENTITY_INTERACTION_RANGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        id("rapier_reach"), 0.75,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .build())));
        captainCoat = item("captain_coat", props -> new Costumes.CostumeItem(Costumes.CAPTAIN, props));
        pirateCoat = item("pirate_coat", props -> new Costumes.CostumeItem(Costumes.PIRATE, props));
        sailorCoat = item("sailor_coat", props -> new Costumes.CostumeItem(Costumes.SAILOR, props));
        seaPearl = item("sea_pearl", Item::new);
        ancientDoubloon = item("ancient_doubloon", Item::new);
        seaAmber = item("sea_amber", Item::new);
        royalCharter = item("royal_charter", Kingdoms.RoyalCharterItem::new);
        sailorGuide = item("sailor_guide", props -> new Item(props.stacksTo(1)) {
            @Override public net.minecraft.world.InteractionResult use(net.minecraft.world.level.Level level,
                    net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
                if (level.isClientSide()) openGuideClient.run();
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
        });
        Maintenance.setup();
        Trim.setup();
        Cannon.setup();
        Firearms.setup();
        Crew.setup();
        ShipAccess.setup();
        Berths.setup();
        mast = block("mast", props -> new Mast(props.strength(6.0f, 12.0f)));
        gaffMast = block("gaff_mast", props -> new Mast(props.strength(6.0f, 12.0f)));
        sail = block("sail", props -> new Sail(props.noCollision().sound(SoundType.WOOL)));
        studdingSail = block("studding_sail", p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(false, 1.18, 0.0, 132.0, -0.15)));
        bermudaSail = block("bermuda_sail",   p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.72, 1.18, 158.0,  0.15)));
        gaffSail = block("gaff_sail",         p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.90, 1.05, 150.0,  0.10)));
        staysail = block("staysail",          p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.76, 1.10, 154.0,  0.20)));
        jibSail = block("jib_sail",           p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.80, 1.14, 156.0,  0.10)));
        lateenSail = block("lateen_sail",     p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.94, 1.08, 152.0,  0.05)));
        lugSail = block("lug_sail",           p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.92, 1.02, 148.0,  0.15)));
        spritSail = block("sprit_sail",       p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.88, 1.00, 146.0,  0.20)));
        spinnakerSail = block("spinnaker_sail", p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(false, 1.40, 0.0, 118.0, -0.25)));
        stormSail = block("storm_sail",       p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  0.78, 0.95, 150.0,  0.90)));
        junkSail = block("junk_sail",         p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  1.04, 1.06, 150.0,  0.55)));
        crabClawSail = block("crab_claw_sail", p -> new Sail(p.noCollision().sound(SoundType.WOOL), new Sail.Spec(true,  1.15, 1.12, 154.0,  0.20)));
        spire = block("spire", Spire::new);
        port = block("port", Port::new);
        Wallet.setup();
        ShipRegistry.setup();
        Costumes.setup();
        Exchange.setup();
        Port.setup();
        Economy.setup();
        HarborFeature.setup();
        OceanFeatures.setup();
        Kingdoms.setup();
        PayloadTypeRegistry.clientboundPlay().register(Launch.TYPE, Launch.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Launch.TYPE, Launch.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Launch.TYPE, (request, ctx) -> {
            var player = ctx.player();
            if (request.pos().closerToCenterThan(player.position(), 6) && !player.isSpectator()
                    && player.level().isLoaded(request.pos()))
                Helm.launch(player.level(), player, request.pos());
        });
        var tabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("fleet"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, tabKey,
            FabricCreativeModeTab.builder()
                .icon(() -> new ItemStack(wheel))
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.tidal_fleet"))
                .displayItems((params, output) -> {
                    output.accept(sailorGuide);
                    output.accept(wheel);
                    output.accept(cutwater);
                    output.accept(figurehead);
                    output.accept(mast);
                    output.accept(gaffMast);
                    output.accept(sail);
                    output.accept(studdingSail);
                    output.accept(bermudaSail);
                    output.accept(gaffSail);
                    output.accept(staysail);
                    output.accept(jibSail);
                    output.accept(lateenSail);
                    output.accept(lugSail);
                    output.accept(spritSail);
                    output.accept(spinnakerSail);
                    output.accept(stormSail);
                    output.accept(junkSail);
                    output.accept(crabClawSail);
                    output.accept(spire);
                    output.accept(winch);
                    output.accept(rail);
                    output.accept(gallery);
                    output.accept(shroud);
                    output.accept(pump);
                    output.accept(harborSign);
                    output.accept(bollard);
                    output.accept(anchor);
                    output.accept(rudder);
                    output.accept(cannon);
                    output.accept(longCannon);
                    output.accept(heavyMortar);
                    output.accept(cannonball);
                    output.accept(chainShot);
                    output.accept(heavyShell);
                    output.accept(leadShot);
                    output.accept(swiftShot);
                    output.accept(heavySlug);
                    output.accept(ironReflexSight);
                    output.accept(tacticalScope);
                    output.accept(sniperScope);
                    output.accept(suppressor);
                    output.accept(flintlockPistol);
                    output.accept(navalMusket);
                    output.accept(sniperMusket);
                    output.accept(blunderbuss);
                    output.accept(cutlass);
                    output.accept(rapier);
                    output.accept(captainCoat);
                    output.accept(pirateCoat);
                    output.accept(sailorCoat);
                    output.accept(seaPearl);
                    output.accept(ancientDoubloon);
                    output.accept(seaAmber);
                    output.accept(royalCharter);
                    output.accept(port);
                })
                .build());
    }
}









