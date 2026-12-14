"""Emit the Archipelago world preset without replacing any vanilla terrain settings."""
from pathlib import Path
import json

root = Path(__file__).resolve().parents[1] / 'src/main/resources'
data = root/'data/tidal_fleet/worldgen'

def write(path, value):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')

def mc(kind,**kwargs): return {'type':'minecraft:'+kind,**kwargs}
def combine(op,a,b): return mc(op,argument1=a,argument2=b)
def add(a,b): return combine('add',a,b)
def mul(a,b): return combine('mul',a,b)
def fn(name,expr):
    write(data/f'density_function/{name}.json',expr)
    return 'tidal_fleet:'+name
def noise(key,h=1,v=1): return mc('noise',noise='minecraft:'+key,xz_scale=h,y_scale=v)
def shifted(key,scale):
    return mc('shifted_noise',noise=key,shift_x='minecraft:shift_x',shift_y=0,shift_z='minecraft:shift_z',xz_scale=scale,y_scale=0)

write(data/'noise/islands.json',dict(firstOctave=-8,amplitudes=[1.0,0.64,0.34,0.16,0.08]))
write(data/'noise/foreshore.json',dict(firstOctave=-5,amplitudes=[1.0,0.5,0.24]))
# The coastline is the -0.15 contour. Biomes, height and spawn search all use the same field.
islands=fn('islands',mc('flat_cache',argument=mc('clamp',min=-0.94,max=0.76,
    input=add(-0.385,mul(1.19,shifted('tidal_fleet:islands',1.14))))))
height=fn('island_height',mc('flat_cache',argument=add(70.2,add(mul(48,islands),
    mul(3.2,shifted('tidal_fleet:foreshore',1.4))))))
depth=fn('island_depth',add(mul(1/64,height),mc('y_clamped_gradient',from_y=-64,to_y=320,from_value=1,to_value=-5)))
terrain=add(mul(5,depth),mul(.16,noise('surface',1.8,1)))
cave=combine('min','minecraft:overworld/caves/spaghetti_2d','minecraft:overworld/caves/entrances')
density=mc('range_choice',input='minecraft:y',min_inclusive=-56,max_exclusive=16,
    when_in_range=combine('min',terrain,cave),when_out_of_range=terrain)
def vein(suffix):
    return mc('abs',argument=mc('interpolated',argument=noise('ore_vein_'+suffix,4,4)))
router=dict(continents=islands,depth=depth,preliminary_surface_level=height,
    final_density=mc('squeeze',argument=mc('interpolated',argument=mc('blend_density',argument=density))),
    erosion='minecraft:overworld/erosion',ridges='minecraft:overworld/ridges',
    temperature=shifted('minecraft:temperature',.5),vegetation=shifted('minecraft:vegetation',.5),
    barrier=noise('aquifer_barrier',1,.5),fluid_level_floodedness=noise('aquifer_fluid_level_floodedness',1,.67),
    fluid_level_spread=noise('aquifer_fluid_level_spread',1,.72),lava=noise('aquifer_lava'),
    vein_gap=noise('ore_gap'),vein_toggle=mc('interpolated',argument=noise('ore_veininess',1.5,1.5)),
    vein_ridged=add(-.08,combine('max',vein('a'),vein('b'))))

def block(name): return mc('block',result_state={'Name':'minecraft:'+name})
def rule(c,r): return mc('condition',if_true=c,then_run=r)
def seq(*entries): return mc('sequence',sequence=list(entries))
def above(y): return mc('y_above',anchor={'absolute':y},surface_depth_multiplier=0,add_stone_depth=False)
def layer(n): return mc('stone_depth',offset=n,add_surface_depth=False,secondary_depth_range=0,surface_type='floor')
def biome(*names): return mc('biome',biome_is=['minecraft:'+n for n in names])
surface=seq(
    rule(mc('vertical_gradient',random_name='tidal_fleet:basement',true_at_and_below={'above_bottom':0},
        false_at_and_above={'above_bottom':5}),block('bedrock')),
    rule(above(12),seq(
        rule(layer(3),seq(
            rule(biome('desert','beach','snowy_beach','warm_ocean'),block('sand')),
            rule(above(66),seq(
                rule(biome('stony_peaks','stony_shore'),block('stone')),
                rule(layer(0),seq(rule(biome('mushroom_fields'),block('mycelium')),block('grass_block'))),
                block('dirt'))),
            rule(above(52),block('sand')),block('gravel'))),block('stone'))),
    rule(mc('vertical_gradient',random_name='tidal_fleet:deep',true_at_and_below={'absolute':-9},
        false_at_and_above={'absolute':0}),block('deepslate')))
spawn=dict(continentalness=[.02,.58],depth=0,erosion=[-1,1],humidity=[-1,1],offset=0,
    temperature=[-.55,.55],weirdness=[-1,1])
write(data/'noise_settings/archipelago.json',dict(aquifers_enabled=True,default_block={'Name':'minecraft:stone'},
    default_fluid={'Name':'minecraft:water','Properties':{'level':'0'}},disable_mob_generation=False,
    legacy_random_source=False,noise=dict(height=384,min_y=-64,size_horizontal=1,size_vertical=2),
    noise_router=router,ore_veins_enabled=True,sea_level=63,spawn_target=[spawn],surface_rule=surface))

def dimension(name,settings,source):
    return {'type':'minecraft:'+name,'generator':mc('noise',biome_source=source,settings=settings)}
write(data/'world_preset/archipelago.json',dict(dimensions={
    'minecraft:overworld':dimension('overworld','tidal_fleet:archipelago',mc('multi_noise',preset='minecraft:overworld')),
    'minecraft:the_nether':dimension('the_nether','minecraft:nether',mc('multi_noise',preset='minecraft:nether')),
    'minecraft:the_end':dimension('the_end','minecraft:end',mc('the_end'))}))
write(root/'data/minecraft/tags/worldgen/world_preset/normal.json',{'replace':False,'values':['tidal_fleet:archipelago']})
for lang,name in [('ru_ru','Архипелаг'),('en_us','Archipelago')]:
    p=root/f'assets/tidal_fleet/lang/{lang}.json'
    loc=json.loads(p.read_text(encoding='utf-8'))
    loc['generator.tidal_fleet.archipelago']=name
    write(p,loc)
