import copy
import csv
import json
from pathlib import Path
from collections import Counter

import litemapy
import nbtlib
from PIL import Image, ImageDraw

VOICE_NAMES = {"silver pulse": "silver rocket", "blue tally": "blue counter", "golden sum": "golden ladder"}
REV = "c89c506f24e5476d822166fa6f87cef1f52bb6ff"
source = Path("redstone-upstream")
output = Path("redstone-pack")
dest = output / "schematics/redstone"
dest.mkdir(parents=True, exist_ok=True)


def port(name, kind, x, y, z, facing=""):
    return dict(name=name, kind=kind, x=x, y=y, z=z, facing=facing)


def bank(name, kind, x, y, z, count=8, facing=""):
    return [port(f"{name} {i}", kind, x, y+2*i, z, facing) for i in range(count)]


specs = [
    ("copper compass", "gates", "Torch NOT gate", None, None,
     [port("Input", "input", 0,2,1,"north"),port("Inverted output", "output",2,1,1)]),
    ("silver pulse", "timing", "Four-tick pulse generator", "latches/pulse-generator-4-tick", (9,0,1,18,6,4),
     [port("Trigger","input",15,2,2,"east"),port("Pulse indicator","output",12,2,2)]),
    ("amber latch", "memory", "Gated data latch", "latches/enable", (0,0,0,7,7,13),
     [port("Data","input",3,2,10,"south"),port("Enable","input",3,4,6,"north"),port("Q","output",2,2,2),port("Inverted Q","output",4,2,2)]),
    ("blue tally", "counters", "Eight-bit pulse counter", "sequential/count-2", None,
     [port("Count","input",2,2,4,"west")] + bank("Count","output",10,2,2)),
    ("golden sum", "arithmetic", "Don’s eight-bit carry-cancel adder", "addition/3-ticks-8-bit-cca-by-don", None,
     bank("A","input",2,3,4,facing="west") + bank("B","input",2,3,7,facing="west") +
     [port("Carry in","input",8,2,6,"south")] + bank("Sum","output",10,2,3) +
     [port("Carry out","output",10,19,3)]),
    ("violet pixel", "displays", "Plot-pixel display", "displays/plot-pixel", None,
     [port("Plot","input",2,3,20,"west"),port("Clear","input",2,6,16,"west")] +
     bank("Address A","input",2,4,19,3,"west") + bank("Address B","input",2,4,21,3,"west") +
     [port("Display","output",4,10,2)]),
]


def clipped(schematic, bounds):
    if bounds is None:
        return schematic, (0,0,0), next(iter(schematic.regions.values()))
    x,y,z,x1,y1,z1 = bounds
    src = next(iter(schematic.regions.values()))
    region = litemapy.Region(0,0,0,x1-x,y1-y,z1-z)
    for dx,dy,dz in region.allblockpos():
        region[dx,dy,dz] = src[x+dx,y+dy,z+dz]
    for entry in src.tile_entities:
        px,py,pz = entry.position
        if x <= px < x1 and y <= py < y1 and z <= pz < z1:
            entity = copy.deepcopy(entry)
            entity.position = px-x,py-y,pz-z
            region.tile_entities.append(entity)
    return region.as_schematic(name=schematic.name, author=schematic.author,
                                description=schematic.description, mc_version=schematic.mc_version), (x,y,z), region


def draw_slice(region, png):
    # A block-grid thumbnail of the actual extracted component, including the trimmed variants.
    colors = {"redstone_wire": "#f45454", "repeater":"#ff9964", "comparator":"#ffb460",
              "redstone_lamp":"#ffc775","lever":"#99f0ab","stone_button":"#a6ebc0",
              "sandstone":"#c8b394","light_gray_wool":"#aab6bf","redstone_torch":"#ff635f",
              "sticky_piston":"#678e5f","observer":"#93a5b4"}
    image=Image.new("RGB",(400,400),"#202b39")
    draw=ImageDraw.Draw(image)
    scale=min(22, 320/max(region.width+region.length, region.height+max(region.width,region.length)))
    cells=[]
    for x,y,z in region.allblockpos():
        block=region[x,y,z].id.split(":")[-1]
        if block=="air" or block.endswith("sign"):
            continue
        cells.append((x,y,z,colors.get(block,"#8496aa")))
    for x,y,z,color in sorted(cells,key=lambda b:(b[0]+b[2],b[1])):
        sx=200+(x-z-(region.width-region.length)/2)*scale
        sy=206+(x+z-(region.width+region.length)/2)*scale/2-(y-region.height/2)*scale
        draw.polygon([(sx-scale*.9,sy),(sx,sy-scale*.48),(sx+scale*.9,sy),(sx,sy+scale*.48)],
                     fill=color,outline="#354353")
    image.save(png)


with (output/"redstone-catalog.tsv").open("w",encoding="utf-8",newline="") as stream:
    writer=csv.writer(stream,delimiter="\t",lineterminator="\n")
    for alias,family,title,path,bounds,ports in specs:
        stem=alias.replace(" ","-")
        if path is None:
            region=litemapy.Region(0,0,0,3,3,3)
            block=litemapy.BlockState
            region[0,0,1]=block("minecraft:stone")
            region[0,1,1]=block("minecraft:stone")
            region[0,2,1]=block("minecraft:lever",face="floor",facing="north",powered="false")
            region[1,1,1]=block("minecraft:redstone_wall_torch",facing="east",lit="true")
            region[2,1,1]=block("minecraft:redstone_lamp",lit="true")
            sch=region.as_schematic(name=title,description="Local build of the standard torch inverter")
            offset=(0,0,0)
        else:
            sch=litemapy.Schematic.load(source/(path.replace("/","-")+".litematic"))
            sch,offset,region=clipped(sch,bounds)
        low=[min(p[i] for p in region.allblockpos() if region[p].id!="minecraft:air") for i in range(3)]
        high=[max(p[i] for p in region.allblockpos() if region[p].id!="minecraft:air") for i in range(3)]
        anchor=((low[0]+high[0])//2,low[1],(low[2]+high[2])//2)
        for item in ports:
            point=tuple(item[a]-offset[i] for i,a in enumerate("xyz"))
            item.update(zip("xyz",point))
            expected=("minecraft:lever","minecraft:stone_button") if item["kind"]=="input" else ("minecraft:redstone_lamp",)
            if region[point].id not in expected:
                raise ValueError((stem,item,region[point]))
        filename=dest/(stem+".litematic")
        if bounds or path is None:
            sch.save(str(filename))
        else:
            filename.write_bytes((source/(path.replace("/","-")+".litematic")).read_bytes())
        draw_slice(region,dest/(stem+".png"))
        data=(json.loads((source/(path.replace("/","-")+".manifest.json")).read_text(encoding="utf-8"))
              if path else {"source_world":"Local torch inverter • upstream logic-gate reference"})
        counts=Counter(region[p].id.split(":")[-1] for p in region.allblockpos() if region[p].id!="minecraft:air")
        summary=", ".join(f"{n} {b.replace('_',' ')}" for b,n in counts.most_common(3))
        details=dict(title=title,family=family,source=data["source_world"],revision=REV,
                     sourceFile=(path+".litematic" if path else None),
                     sourceUrl=(f"https://github.com/Rektoooooo/computational-redstone/blob/{REV}/worlds/primitives/{path}.litematic"
                                if path else f"https://github.com/Rektoooooo/computational-redstone/tree/{REV}/redstone-logic-gates"),
                     labels=data.get("labels",[]), status="Ready for in-game circuit checks",
                     dimensions=f"{region.width} × {region.height} × {region.length}", materials=summary,
                     blocks=sum(counts.values()), materialCounts=dict(counts), ports=ports)
        (dest/(stem+".component.json")).write_text(json.dumps(details,indent=2,ensure_ascii=False)+"\n",encoding="utf-8")
        writer.writerow((f"redstone/{stem}.litematic","redstone",VOICE_NAMES.get(alias, alias),*anchor))
        print(alias,details["dimensions"],anchor)
