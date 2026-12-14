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
    static EntityType<Cannonball> cannonballEntity;
    static Helm wheel;
    static Port port;
    static Block mast, sail, spire, winch, rail, gallery, shroud, pump, harborSign, bollard, anchor, cannon, rudder;
    static Item cannonball, leadShot, flintlockPistol, navalMusket, blunderbuss, cutlass, rapier, captainCoat, pirateCoat, sailorCoat, seaPearl, ancientDoubloon, seaAmber, royalCharter;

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
        var key = ResourceKey.create(Registries.ENTITY_TYPE, id("ship"));
        ship = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
            EntityType.Builder.<Ship>of(Ship::new, MobCategory.MISC)
                .sized(1.05f, 1.1f).clientTrackingRange(12).updateInterval(1).noLootTable().noSummon().build(key));
        var ballKey = ResourceKey.create(Registries.ENTITY_TYPE, id("cannonball"));
        cannonballEntity = Registry.register(BuiltInRegistries.ENTITY_TYPE, ballKey,
            EntityType.Builder.<Cannonball>of(Cannonball::new, MobCategory.MISC)
                .sized(0.42f, 0.42f).clientTrackingRange(8).updateInterval(2).noLootTable().build(ballKey));
        wheel = block("helm", Helm::new);
        winch=block("winch",Furniture::new);
        rail=block("rail",Rail::new);
        gallery=block("gallery",Furniture::new);
        shroud=block("shroud",props -> new Furniture(props.noCollision()));
        pump=block("pump",Furniture::new);
        harborSign=block("harbor_sign",props -> new Furniture(props.noCollision()));
        bollard=block("bollard",Furniture::new);
        anchor=block("anchor",Furniture::new);
        rudder=block("rudder",Furniture::new);
        cannon=block("cannon",props -> new Cannon(props.strength(3.0f).sound(SoundType.METAL)));
        cannonball = item("cannonball", props -> new Item(props.stacksTo(16)));
        leadShot = item("lead_shot", props -> new Item(props.stacksTo(64)));
        flintlockPistol = item("flintlock_pistol", props -> new Firearms.FirearmItem(
            props.durability(240), Ballistics.LEAD_SHOT, 1, 2.75, 0.022, 9.5f, 24, 0.08, 1.55f));
        navalMusket = item("naval_musket", props -> new Firearms.FirearmItem(
            props.durability(300), Ballistics.LEAD_SHOT, 1, 3.65, 0.006, 14.5f, 44, 0.14, 1.20f));
        blunderbuss = item("blunderbuss", props -> new Firearms.FirearmItem(
            props.durability(260), Ballistics.GRAPESHOT, 7, 2.15, 0.11, 3.8f, 52, 0.24, 0.92f));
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
        Maintenance.setup();
        Trim.setup();
        Cannon.setup();
        mast = block("mast", Mast::new);
        sail = block("sail", props -> new Sail(props.noCollision().sound(SoundType.WOOL)));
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
                    output.accept(wheel);
                    output.accept(mast);
                    output.accept(sail);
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
                    output.accept(cannonball);
                    output.accept(leadShot);
                    output.accept(flintlockPistol);
                    output.accept(navalMusket);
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









