"""Writes the bestiary pages for world enemies and rare bosses (data/kingdom_core/kingdom_bestiary/<id>.json).

    python3 tools/bestiary/make_bestiary.py .

Text lives here; names come from en_us.json and drops from the loot tables, so re-run it after changing either.
"""
import json, glob, os, sys
R = sys.argv[1]
lang = json.load(open(f'{R}/src/main/resources/assets/kingdom_core/lang/en_us.json'))
VAN = {'snowball':'Snowballs','glass_bottle':'Glass bottles','redstone':'Redstone','slime_ball':'Slimeballs','bone':'Bones',
 'rotten_flesh':'Rotten flesh','feather':'Feathers','amethyst_shard':'Amethyst shards','sand':'Sand','string':'String',
 'spider_eye':'Spider eyes','packed_ice':'Packed ice','arrow':'Arrows','gold_ingot':'Gold ingots','cobblestone':'Cobblestone',
 'glowstone_dust':'Glowstone dust','clay_ball':'Clay','mud':'Mud','moss_block':'Moss','red_mushroom':'Red mushrooms','leather':'Leather',
 'gold_nugget':'Gold nuggets','blaze_powder':'Blaze powder','porkchop':'Raw porkchops','sweet_berries':'Sweet berries','stick':'Sticks',
 'raw_iron':'Raw iron','torch':'Torches','phantom_membrane':'Phantom membranes','blaze_rod':'Blaze rods','magma_cream':'Magma cream'}
def iname(full):
    ns, p = full.split(':')
    if ns == 'minecraft': return VAN.get(p, p.replace('_',' ').capitalize())
    return lang.get(f'item.kingdom_core.{p}', p.replace('_',' ').title())
def drops(eid):
    f = f'{R}/src/main/resources/data/kingdom_core/loot_table/entities/{eid}.json'
    out = []
    for pool in json.load(open(f)).get('pools', []):
        ch = None
        for c in pool.get('conditions', []):
            if 'chance' in c: ch = c['chance']
        for e in pool.get('entries', []):
            if e.get('type') != 'minecraft:item': continue
            c2 = ch
            for c in e.get('conditions', []):
                if 'chance' in c: c2 = c['chance']
            out.append(iname(e['name']) + (f' ({round(c2*100)}% chance)' if c2 is not None and c2 < 1 else ''))
    return out
def first_drop(eid):
    f = f'{R}/src/main/resources/data/kingdom_core/loot_table/entities/{eid}.json'
    for pool in json.load(open(f)).get('pools', []):
        for e in pool.get('entries', []):
            if e.get('name','').startswith('kingdom_core:'): return e['name']
    return f'kingdom_core:{eid}_spawn_egg'

RINGS = {1:'200', 2:'500', 3:'1,000', 4:'1,700', 5:'2,600'}
E = {}
def enemy(eid, tier, where, desc, tips, icon=None):
    E[eid] = dict(tier=tier, where=where, desc=desc, tips=tips, icon=icon)

enemy('road_bandit',1,'Plains, savannas and hills, by day or night.','A hooded bandit with a short sword. Snatches a few of your coins on a hit and runs for it.',
 ['Kill it before it gets away: you get your coins back, plus its own.','It runs once it has stolen; a bow or a quick sprint catches it.'])
enemy('tunnel_goblin',1,'Dark caves, anywhere underground.','A small goblin with a miner\'s lamp. Quick, grabs coins and scurries off into the tunnels.',
 ['Kill it to get your coins back.','Light up the cave: it only comes out in the dark.'])
enemy('thornling',1,'Forests.','A round thorny bush on twig legs. Comes in little groups.',
 ['Hitting it pricks you back. Wear armour or use a bow.','Weak alone; clear the group one at a time.'])
enemy('bog_slime',1,'Swamps.','A murky, see-through slime. Leaves poison puddles behind while it chases you.',
 ['Don\'t stand in its puddles.','Big ones split into smaller ones when they die.'])
enemy('sand_slime',1,'Deserts and badlands, in the open.','A sandy cube. Its touch throws sand in your eyes for a moment.',
 ['Keep it at sword\'s length; the blindness only lasts a moment.','Splits into smaller slimes when it dies.'])
enemy('marsh_wisp',1,'Swamps, at night.','A floating ball of pale light. Its touch slows you and drains a little health.',
 ['It flies: a bow is the easy way.','Don\'t let several touch you at once.'])
enemy('night_bat',1,'Anywhere at night.','Small red-eyed bats that come in swarms. Weak alone, annoying together.',
 ['Sweep attacks hit several at once.','Stand still against a wall so they come to you.'])
enemy('greenwood_archer',2,'Forests (elf groves).','A blond elf in a green hood with a longbow. Leaves you alone until you chop trees in its grove or hit an elf; then patrols of three shoot you while backing away.',
 ['Don\'t chop trees near elves unless you want a fight.','Close the gap fast: it backs away to shoot.','A shield blocks its arrows.'])
enemy('mossback_troll',2,'Forests, in the open.','A grey stone-skinned troll with moss and red mushrooms on its back. Sleeps curled up as a mossy mound until you get close or hit it.',
 ['Big, slow and heals fast: keep hitting it so it can\'t heal.','Fire stops its healing.','Look out for mossy mounds that have eyes.'])
enemy('bloodthrall',2,'Anywhere at night, often near a Vampire Noble.','A grey, hunched servant of the vampires. Weak, but each hit it lands heals the nearest Vampire Noble.',
 ['Kill the thralls first, or the Noble keeps healing.'])
enemy('gloom_slime',2,'Any cave, or anywhere once it is dark.','A pitch-black slime with purple eyes. Eats the torches and lanterns around you, then fights in the dark.',
 ['Bring spare torches.','Its touch can bring the Darkness for a moment.'])
enemy('shale_slime',2,'Mountains.','A slime that looks just like a cobblestone block, with a hard shell.',
 ['Swords barely scratch it. Use a pickaxe or a mace.','A cobblestone block that moves is not a block.'])
enemy('carrion_ghoul',2,'Plains, savannas and hills, at night.','A fast, thin ghoul that hunts in packs. Its claws make food heal half as much for a while.',
 ['Bring food.','Fight with your back to a wall so the pack can\'t surround you.'])
enemy('bog_crone',2,'Swamps.','A swamp witch who throws poison and slowness potions and drinks healing when she\'s hurt.',
 ['Rush her: she\'s weak up close.','Hit her while she drinks, or she heals right back.','Milk clears her poison.'])
enemy('sun_cursed',2,'Deserts and badlands.','A mummy with ember eyes. Its touch sets you on fire; it doesn\'t burn itself.',
 ['Fire resistance potions make it harmless.','Fight near water so you can put yourself out.'])
enemy('hill_troll',2,'Plains, savannas and hills.','A tan troll that throws boulders at anyone out of reach. Unlike its forest cousin, it doesn\'t nap.',
 ['Hiding behind cover doesn\'t help for long: get close.','Boulders knock you back; don\'t fight it on a cliff edge.'])
enemy('moss_wolf',2,'Forests.','A grey wolf grown over with moss. Hunts in packs; hurt one and the whole pack comes for you.',
 ['Count the pack before you swing.','A shield and a sword with sweeping edge are your friends.'])
enemy('thorn_boar',2,'Forests.','A brown boar with thorny sticks on its back. Charges from range.',
 ['Sidestep the charge, then hit it from the side.','Hitting it pricks you back.'])
enemy('mire_grabber',2,'Swamps.','A mud lump with long arms. Barely moves, but drags anyone close into its reach and holds them.',
 ['Keep your distance and use a bow.','If it grabs you, hit back: you can\'t walk away.'])
enemy('cliff_harpy',2,'Mountains.','A winged harpy that swoops down from the cliffs. Her talons knock you back.',
 ['Fight away from edges.','Hit her as she swoops in, or shoot her out of the air.'])
enemy('greenwood_warden',3,'Forests (elf groves), leading patrols.','An elf in bark-and-gold armour with a vine-wrapped glaive. Leads elf patrols. In a fight it raises short-lived walls of flowering leaves and shields nearby elves.',
 ['Its leaf walls break on their own; walk around them.','Take out the archers first, or the Warden keeps shielding them.','Leaves the grove alone if you do.'])
enemy('werewolf',3,'Anywhere in the open, mostly at night.','By day a scruffy traveller who leaves you alone. At night he turns into a grey, yellow-eyed wolf-beast that leaps at you and makes you bleed. Stronger on a full moon.',
 ['Its bite can pass on the werewolf curse. The Alchemist can lift it for coins.','Fight it by day if you can.','Its leap is easy to see coming: step aside.'])
enemy('grave_knight',3,'Anywhere in the open at night.','A skeleton in rusty plate. Its shield stops arrows from the front.',
 ['Arrows from the front bounce off: get behind it or fight up close.','Its shield only stops arrows: swords and axes always land.'])
enemy('wailing_banshee',3,'Anywhere in the open at night.','A floating ghost. Every few seconds she screams: everyone close is slowed, weakened and hurt.',
 ['Back off when she draws breath, then go in again.','A bow keeps you outside her scream.'])
enemy('blizzard_wraith',3,'Snowy lands.','A spirit of snow that throws freezing snowballs and chills you on a hit.',
 ['Leather boots stop you sinking in powder snow while you fight.','Fire and fire aspect work well.'])
enemy('dune_scorpion',3,'Deserts and badlands.','A big sand-coloured scorpion with a purple sting that poisons.',
 ['Bring milk or a healing potion for the poison.','Its sting has short reach: strike and step back.'])
enemy('dune_burrower',3,'Deserts and badlands.','A giant sand worm that waits buried, bursts up when you get close, and burrows away when hurt.',
 ['Watch for shifting sand.','Hit it hard while it\'s up; it digs away when hurt.'])
enemy('duskblade',4,'Deep caves: the Deeprock (y 0) and below, in the dark.','A grey-skinned dark elf with two poison daggers, trailing shadow. Blinks behind you, and its hits blind and poison. Rival of the Greenwood elves.',
 ['When it vanishes, turn around: it\'s behind you.','Bring milk for the poison.','Light the cave so you can see it coming.'])
enemy('vampire_noble',4,'Anywhere in the open at night.','A pale noble in a crimson coat. Its hits drain your health to heal itself. When low it bursts into a cloud of bats and reappears nearby. Burns in sunlight.',
 ['Its bite can pass on the vampire curse. The Alchemist can lift it for coins.','Kill the Bloodthralls first.','Lure it into the dawn.'])
enemy('bone_caller',4,'Anywhere in the open at night.','A necromancer who keeps its distance and raises skeletons, up to four at a time.',
 ['Go for the Bone Caller, not the skeletons.','A bow or a charge gets you past its guards.'])
enemy('frost_troll',4,'Snowy peaks.','A pale blue troll in an ice shell. Its blows freeze you.',
 ['Fire melts it twice as fast.','Don\'t let it pin you in powder snow.'])
enemy('crystal_golem',4,'The Abyss (y -32 and below), in the dark.','A slow dark-stone golem grown with crystals. Shrugs off swords.',
 ['Swords barely scratch it. Use a pickaxe or a mace.','It\'s slow: hit and step back.'])

B = {
 'grimtooth': ('Rivers, by day.', 'A huge river troll who picks a spot on the river and asks travellers for a toll. Pay and pass in peace, or refuse and fight.',
   ['Right-click him to pay the toll if you don\'t want a fight.','He slams the ground every few seconds and knocks everyone back: don\'t fight by deep water.']),
 'mother_gloam': ('Swamps, by day.', 'A towering see-through swamp slime. Sheds Bog Slimes as she loses health and swallows the nearest player for a few seconds.',
   ['If she swallows you, keep hitting: it only lasts a few seconds.','Clear the Bog Slimes she sheds before they pile up.']),
 'crimson_countess': ('Anywhere, on a blood moon night. Gone at dawn.', 'The vampire queen. Makes three mirror copies of herself around you and swaps places with one. Her rapier heals her on every hit.',
   ['Only the real Countess casts a shadow.','Her bite can pass on the vampire curse.','Hold out until dawn if it goes badly: she leaves.']),
 'pale_alpha': ('Anywhere, at night. Gone at dawn.', 'A huge white werewolf. Hunts the strongest hunter nearby, howls to call werewolves to its side, leaps, and its bite makes you bleed.',
   ['It goes for whoever has killed the most monsters: protect them.','Kill the werewolves it calls, or you\'ll be swarmed.','Its bite can pass on the werewolf curse.']),
 'hollow_stag': ('Forests, at night. Gone at dawn.', 'A huge stag of mist and bone. Blinks from tree to tree, calls spirit wolves of blue light and charges with its antlers. Its chill slows everyone near it.',
   ['Follow the glow of its antlers in the fog.','Kill the spirit wolves fast; they break easily.','Fight in a clearing so it has no trees to blink between.']),
 'ilvrae': ('Deep underground, holding court in a cave.', 'The dark elf queen. Blinks behind whoever she fights, calls two shadow copies of herself that really hit, and her blade brings the Darkness.',
   ['Her shadow copies break fast: clear them, then focus on her.','Turn around when she vanishes.','Light the cave before the fight.']),
 'cinderwing': ('Badlands, by day.', 'A young ember dragon. Strafes high above its target with volleys of fire bolts, then swoops down to fight up close.',
   ['Fire resistance potions make the fire bolts harmless.','Hit hard when it lands; bows work while it circles.','Its fire burns players, never the land.']),
}
SECRET = {'grimtooth':'tollbreaker_maul','mother_gloam':'gelheart_chestplate','crimson_countess':'crimson_kiss','pale_alpha':'moonhide_hood',
 'hollow_stag':'hollowhorn','ilvrae':'veilstep_boots','cinderwing':'wyrmscale_shield'}

out = f'{R}/src/main/resources/data/kingdom_core/kingdom_bestiary'
ECON = json.load(open(f'{R}/src/main/resources/data/kingdom_core/kingdom_settings/economy.json'))
def kill_coins(eid):
    c = ECON.get('mob_kill_coins', 1) + ECON.get('kill_coin_bonus', {}).get('kingdom_core:' + eid, 0)
    return [f'{c} coin{"" if c == 1 else "s"} a kill']
def old_icon(eid):
    # keep the page icon when its trophy drop was cut (lean loot 2026-12-18): the item still exists
    f = f'{out}/{eid}.json'
    return json.load(open(f)).get('icon') if os.path.exists(f) else None
n = 0
for i, (eid, e) in enumerate(sorted(E.items(), key=lambda kv: (kv[1]['tier'], kv[0]))):
    d = {'_comment': 'World enemy page. Text is Draft. Drops follow the loot table.', 'category': 'enemy',
         'name': lang[f'entity.kingdom_core.{eid}'], 'entity': f'kingdom_core:{eid}', 'icon': e['icon'] or old_icon(eid) or first_drop(eid),
         'order': 100 + i, 'tier': e['tier'],
         # Deeprock/Abyss enemies: those layers are a tier harder, so they live one ring closer to town (rules/DepthLayers).
         'where': e['where'] + (f' From about {RINGS[e["tier"] - 1]} blocks out from town (the deep layers are a tier harder).'
                                if ('Deeprock' in e['where'] or 'Abyss' in e['where'])
                                else f' Tier {e["tier"]}: from about {RINGS[e["tier"]]} blocks out from town.'),
         'description': e['desc'], 'tips': e['tips'], 'drops': drops(eid) + kill_coins(eid)}
    json.dump(d, open(f'{out}/{eid}.json', 'w'), indent=2, ensure_ascii=False); n += 1
for i, (bid, (where, desc, tips)) in enumerate(B.items()):
    dr = [iname('kingdom_core:' + SECRET[bid]) + ' (secret item, for everyone who helped)'] + drops(bid) + ['150 coins for everyone who helped']
    d = {'_comment': 'Rare boss page. Text is Draft. Drops follow the loot table and RareBosses.', 'category': 'rare',
         'name': lang[f'entity.kingdom_core.{bid}'], 'entity': f'kingdom_core:{bid}', 'icon': 'kingdom_core:' + SECRET[bid],
         'order': 50 + i, 'where': where + ' Comes about every 3 hours; a server message hints at the direction.',
         'description': desc, 'tips': tips, 'drops': dr}
    json.dump(d, open(f'{out}/{bid}.json', 'w'), indent=2, ensure_ascii=False); n += 1
print(n, 'pages')
