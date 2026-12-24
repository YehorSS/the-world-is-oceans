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
    static EntityType<SeaMonsters.Tentacle> krakenTentacle;
    static Helm wheel, bridgeHelm;
    static Port port;
    static Block mast, gaffMast, sail, studdingSail, bermudaSail, gaffSail, staysail, jibSail, lateenSail, lugSail, spritSail, spinnakerSail, stormSail, junkSail, crabClawSail,
        spire, winch, rail, gallery, shroud, pump, harborSign, bollard, anchor, cannon, longCannon, heavyMortar, rudder, cutwater, figurehead,
        oarlock, steamBoiler, steamEngine, gasEngine, petrolEngine,
        dieselEngine, v8Engine, steamTurbine, electricMotor, radialEngine,
        paddleWheel, propeller, brassPropeller, twinPropeller, heavyPropeller,
        smokestack, exhaustPipe,
        fuelPipe, driveShaft, fuelTank, coalBunker, oilDeposit, oilPump, fuelRefinery, cargoCrate;
    static Item cannonball, chainShot, heavyShell, leadShot, swiftShot, heavySlug,
        ironReflexSight, tacticalScope, sniperScope, suppressor,
        cannonLongBarrel, cannonRifledBreech, cannonHeavyChamber,
        flintlockPistol, navalMusket, sniperMusket, blunderbuss,
        cutlass, rapier, boardingAxe, admiralSaber, corsairDagger, navalMachete,
        upgOilFilter, upgTurbocharger, upgSparkPlugs, upgIntercooler, upgFuelInjector,
        upgForgedPistons, upgFlywheel, upgExhaustManifold, upgSupercharger, upgEcuChip,
        captainCoat, pirateCoat, sailorCoat, seaPearl, ancientDoubloon, seaAmber, royalCharter, sailorGuide, engineGuide,
        seaAtlas, grapplingHook, shipDinghy, letterOfMarque, contrabandChest, fuelCanister, gasCylinder, crudeOilBucket;
    static Runnable openGuideClient = () -> {};
    static Runnable openEngineGuideClient = () -> {};
    static Runnable openAtlasClient = () -> {};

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
        var krakenKey = ResourceKey.create(Registries.ENTITY_TYPE, id("kraken_tentacle"));
        krakenTentacle = Registry.register(BuiltInRegistries.ENTITY_TYPE, krakenKey,
            EntityType.Builder.<SeaMonsters.Tentacle>of(SeaMonsters.Tentacle::new, MobCategory.MONSTER)
                .sized(0.95f, 3.6f).eyeHeight(2.8f).clientTrackingRange(16).updateInterval(2).noLootTable().build(krakenKey));
        net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry.register(krakenTentacle,
            Mob.createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 45.0)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, 0.25));
        wheel = block("helm", Helm::new);
        bridgeHelm = block("bridge_helm", props -> new Helm(props.strength(3.0f, 8.0f).sound(SoundType.METAL).lightLevel(s -> 8)));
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
        oarlock=block("oarlock",props -> new Furniture(props.strength(1.8f)));
        steamBoiler=block("steam_boiler",props -> new Furniture(props.strength(3.5f, 9.0f).sound(SoundType.METAL).lightLevel(s -> 9)));
        steamEngine=block("steam_engine",props -> new Furniture(props.strength(3.5f, 9.0f).sound(SoundType.METAL)));
        gasEngine=block("gas_engine",props -> new Furniture(props.strength(3.2f, 8.5f).sound(SoundType.METAL)));
        petrolEngine=block("petrol_engine",props -> new Furniture(props.strength(3.0f, 8.0f).sound(SoundType.METAL)));
        dieselEngine=block("diesel_engine",props -> new Furniture(props.strength(3.8f, 9.5f).sound(SoundType.METAL)));
        v8Engine=block("v8_marine_engine",props -> new Furniture(props.strength(3.4f, 8.5f).sound(SoundType.METAL)));
        steamTurbine=block("steam_turbine",props -> new Furniture(props.strength(3.6f, 9.0f).sound(SoundType.METAL)));
        electricMotor=block("electric_motor",props -> new Furniture(props.strength(3.0f, 8.0f).sound(SoundType.COPPER)));
        radialEngine=block("heavy_radial_engine",props -> new Furniture(props.strength(4.0f, 10.0f).sound(SoundType.METAL)));
        paddleWheel=block("paddle_wheel",props -> new Furniture(props.strength(2.5f, 6.0f)));
        propeller=block("propeller",props -> new Furniture(props.strength(3.0f, 8.0f).sound(SoundType.METAL)));
        brassPropeller=block("brass_propeller",props -> new Furniture(props.strength(3.2f, 8.5f).sound(SoundType.COPPER)));
        twinPropeller=block("twin_propeller",props -> new Furniture(props.strength(3.4f, 9.0f).sound(SoundType.METAL)));
        heavyPropeller=block("heavy_propeller",props -> new Furniture(props.strength(4.0f, 10.0f).sound(SoundType.METAL)));
        smokestack=block("smokestack",props -> new Furniture(props.strength(2.5f, 7.0f).sound(SoundType.METAL)));
        exhaustPipe=block("exhaust_pipe",props -> new Furniture(props.strength(2.0f, 6.0f).sound(SoundType.METAL)));
        fuelPipe=block("fuel_pipe",props -> new Machinery.ConduitBlock(props.strength(1.8f, 5.0f).sound(SoundType.COPPER), false));
        driveShaft=block("drive_shaft",props -> new Machinery.ConduitBlock(props.strength(2.5f, 7.0f).sound(SoundType.METAL), true));
        fuelTank=block("fuel_tank",props -> new Machinery.FuelTankBlock(props.strength(2.8f, 7.0f).sound(SoundType.METAL)));
        coalBunker=block("coal_bunker",props -> new Machinery.FuelTankBlock(props.strength(2.8f, 7.0f).sound(SoundType.METAL)));
        oilDeposit=block("oil_deposit",props -> new Machinery.OilDepositBlock(props.strength(2.2f, 6.0f).sound(SoundType.DEEPSLATE)));
        oilPump=block("oil_pump",props -> new Machinery.OilPumpBlock(props.strength(3.0f, 8.0f).sound(SoundType.METAL)));
        fuelRefinery=block("fuel_refinery",props -> new Machinery.RefineryBlock(props.strength(3.2f, 8.5f).sound(SoundType.METAL).lightLevel(s -> 7)));
        cargoCrate=block("cargo_crate",props -> new Furniture(props.strength(2.0f)));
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
        cannonLongBarrel = item("cannon_long_barrel", props -> new Item(props.stacksTo(16)));
        cannonRifledBreech = item("cannon_rifled_breech", props -> new Item(props.stacksTo(16)));
        cannonHeavyChamber = item("cannon_heavy_chamber", props -> new Item(props.stacksTo(16)));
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
        boardingAxe = item("boarding_axe", props -> new Item(props.durability(460).attributes(
            net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, 9.5,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, -2.7,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .build())));
        admiralSaber = item("admiral_saber", props -> new Item(props.durability(520).attributes(
            net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, 8.5,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, -1.9,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ENTITY_INTERACTION_RANGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        id("saber_reach"), 0.4,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .build())));
        corsairDagger = item("corsair_dagger", props -> new Item(props.durability(310).attributes(
            net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, 5.5,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, -1.1,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .build())));
        navalMachete = item("naval_machete", props -> new Item(props.durability(440).attributes(
            net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, 8.0,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, -2.0,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.MAINHAND)
                .build())));
        upgOilFilter = item("upg_oil_filter", props -> new Item(props.stacksTo(16)));
        upgTurbocharger = item("upg_turbocharger", props -> new Item(props.stacksTo(16)));
        upgSparkPlugs = item("upg_spark_plugs", props -> new Item(props.stacksTo(16)));
        upgIntercooler = item("upg_intercooler", props -> new Item(props.stacksTo(16)));
        upgFuelInjector = item("upg_fuel_injector", props -> new Item(props.stacksTo(16)));
        upgForgedPistons = item("upg_forged_pistons", props -> new Item(props.stacksTo(16)));
        upgFlywheel = item("upg_flywheel", props -> new Item(props.stacksTo(16)));
        upgExhaustManifold = item("upg_exhaust_manifold", props -> new Item(props.stacksTo(16)));
        upgSupercharger = item("upg_supercharger", props -> new Item(props.stacksTo(16)));
        upgEcuChip = item("upg_ecu_chip", props -> new Item(props.stacksTo(16)));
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
        engineGuide = item("engine_guide", props -> new Item(props.stacksTo(1)) {
            @Override public net.minecraft.world.InteractionResult use(net.minecraft.world.level.Level level,
                    net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
                if (level.isClientSide()) openEngineGuideClient.run();
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
        });
        seaAtlas = item("sea_atlas", props -> new Item(props.stacksTo(1)) {
            @Override public net.minecraft.world.InteractionResult use(net.minecraft.world.level.Level level,
                    net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
                if (level.isClientSide()) openAtlasClient.run();
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
        });
        grapplingHook = item("grappling_hook", NavalTools.GrapplingHookItem::new);
        shipDinghy = item("ship_dinghy", NavalTools.DinghyItem::new);
        letterOfMarque = item("letter_of_marque", props -> new Item(props.stacksTo(1)));
        contrabandChest = item("contraband_chest", props -> new Item(props.stacksTo(16)));
        fuelCanister = item("fuel_canister", props -> new Item(props.stacksTo(16)));
        gasCylinder = item("gas_cylinder", props -> new Item(props.stacksTo(16)));
        crudeOilBucket = item("crude_oil_bucket", props -> new Item(props.stacksTo(1)));
        Maintenance.setup();
        Machinery.setup();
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
        Piracy.setup();
        SeaAtlas.setup();
        SeaMonsters.setup();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(Ship::cleanAllServerShips);
        PayloadTypeRegistry.clientboundPlay().register(Launch.TYPE, Launch.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Launch.TYPE, Launch.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Launch.TYPE, (request, ctx) -> {
            var player = ctx.player();
            if (request.pos().closerToCenterThan(player.position(), 6) && !player.isSpectator()
                    && player.level().isLoaded(request.pos()))
                Helm.launch(player.level(), player, request.pos());
        });
        // Split Creative Mode into 4 organized category tabs: Sailing, Machinery, Weapons, Trade & Ports
        var sailTabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("fleet"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, sailTabKey,
            FabricCreativeModeTab.builder()
                .icon(() -> new ItemStack(wheel))
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.tidal_fleet.sailing"))
                .displayItems((params, output) -> {
                    output.accept(sailorGuide);
                    output.accept(seaAtlas);
                    output.accept(wheel);
                    output.accept(rudder);
                    output.accept(cutwater);
                    output.accept(figurehead);
                    output.accept(oarlock);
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
                    output.accept(bollard);
                    output.accept(anchor);
                    output.accept(grapplingHook);
                    output.accept(shipDinghy);
                })
                .build());

        var mechTabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("machinery"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, mechTabKey,
            FabricCreativeModeTab.builder()
                .icon(() -> new ItemStack(v8Engine))
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.tidal_fleet.machinery"))
                .displayItems((params, output) -> {
                    output.accept(engineGuide);
                    output.accept(bridgeHelm);
                    output.accept(steamBoiler);
                    output.accept(steamEngine);
                    output.accept(steamTurbine);
                    output.accept(gasEngine);
                    output.accept(petrolEngine);
                    output.accept(dieselEngine);
                    output.accept(v8Engine);
                    output.accept(electricMotor);
                    output.accept(radialEngine);
                    output.accept(paddleWheel);
                    output.accept(propeller);
                    output.accept(brassPropeller);
                    output.accept(twinPropeller);
                    output.accept(heavyPropeller);
                    output.accept(driveShaft);
                    output.accept(fuelPipe);
                    output.accept(smokestack);
                    output.accept(exhaustPipe);
                    output.accept(coalBunker);
                    output.accept(fuelTank);
                    output.accept(oilDeposit);
                    output.accept(oilPump);
                    output.accept(fuelRefinery);
                    output.accept(crudeOilBucket);
                    output.accept(fuelCanister);
                    output.accept(gasCylinder);
                    output.accept(upgOilFilter);
                    output.accept(upgTurbocharger);
                    output.accept(upgSparkPlugs);
                    output.accept(upgIntercooler);
                    output.accept(upgFuelInjector);
                    output.accept(upgForgedPistons);
                    output.accept(upgFlywheel);
                    output.accept(upgExhaustManifold);
                    output.accept(upgSupercharger);
                    output.accept(upgEcuChip);
                })
                .build());

        var weaponsTabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("weapons"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, weaponsTabKey,
            FabricCreativeModeTab.builder()
                .icon(() -> new ItemStack(admiralSaber))
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.tidal_fleet.weapons"))
                .displayItems((params, output) -> {
                    output.accept(cutlass);
                    output.accept(rapier);
                    output.accept(admiralSaber);
                    output.accept(boardingAxe);
                    output.accept(corsairDagger);
                    output.accept(navalMachete);
                    output.accept(flintlockPistol);
                    output.accept(navalMusket);
                    output.accept(sniperMusket);
                    output.accept(blunderbuss);
                    output.accept(ironReflexSight);
                    output.accept(tacticalScope);
                    output.accept(sniperScope);
                    output.accept(suppressor);
                    output.accept(leadShot);
                    output.accept(swiftShot);
                    output.accept(heavySlug);
                    output.accept(cannon);
                    output.accept(longCannon);
                    output.accept(heavyMortar);
                    output.accept(cannonLongBarrel);
                    output.accept(cannonRifledBreech);
                    output.accept(cannonHeavyChamber);
                    output.accept(cannonball);
                    output.accept(chainShot);
                    output.accept(heavyShell);
                })
                .build());

        var tradeTabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("trade"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, tradeTabKey,
            FabricCreativeModeTab.builder()
                .icon(() -> new ItemStack(ancientDoubloon))
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.tidal_fleet.trade"))
                .displayItems((params, output) -> {
                    output.accept(port);
                    output.accept(harborSign);
                    output.accept(cargoCrate);
                    output.accept(captainCoat);
                    output.accept(pirateCoat);
                    output.accept(sailorCoat);
                    output.accept(letterOfMarque);
                    output.accept(contrabandChest);
                    output.accept(seaPearl);
                    output.accept(ancientDoubloon);
                    output.accept(seaAmber);
                    output.accept(royalCharter);
                })
                .build());
    }
}









