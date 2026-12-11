import csv
import json
from pathlib import Path
from collections import Counter

from litemapy import BlockState, Region


ROOT = Path("redstone-gates")
DEST = ROOT / "schematics/redstone"
REV = "c89c506f24e5476d822166fa6f87cef1f52bb6ff"
GATES = {
    "or": ("ruby branch", "OR gate", (0, 1, 1, 1)),
    "nor": ("silver stone", "NOR gate", (1, 0, 0, 0)),
    "and": ("amber bridge", "AND gate", (0, 0, 0, 1)),
    "nand": ("copper tower", "NAND gate", (1, 1, 1, 0)),
    "xor": ("violet signal", "XOR gate", (0, 1, 1, 0)),
    "xnor": ("golden mirror", "XNOR gate", (1, 0, 0, 1)),
}
FACING = {"north":"south","east":"west","south":"north","west":"east"}
DIRS = {"north":(0,-1),"east":(1,0),"south":(0,1),"west":(-1,0)}


class Gate:
    def __init__(self):
        self.cells = {}

    def block(self, x, z, name, y=1, **properties):
        pos = (x, y, z)
        if pos in self.cells:
            raise ValueError(f"Two blocks at {pos}")
        self.cells[pos] = BlockState("minecraft:" + name, **properties)
        if y == 1:
            self.cells.setdefault((x,0,z), BlockState("minecraft:stone"))

    def lever(self, x, z):
        self.block(x,z,"stone")
        self.block(x,z,"lever",y=2,face="floor",facing="north",powered="false")

    def repeater(self, x, z, output, powered=False):
        self.block(x,z,"repeater",facing=FACING[output],delay="1",locked="false",powered=str(powered).lower())

    def torch(self, x, z, output, lit=True):
        self.block(x,z,"redstone_wall_torch",facing=output,lit=str(lit).lower())

    def dust(self, x, z, power=0):
        self.block(x,z,"redstone_wire",power=str(power))

    def region(self):
        width, height, length = (max(pos[i] for pos in self.cells)+1 for i in range(3))
        region = Region(0,0,0,width,height,length)
        for p, state in self.cells.items():
            if state.id == "minecraft:redstone_wire":
                x,y,z = p
                sides = {}
                for name,(dx,dz) in DIRS.items():
                    other = self.cells.get((x+dx,y,z+dz))
                    connect = other is not None and other.id in {"minecraft:redstone_wire","minecraft:repeater",
                                "minecraft:comparator","minecraft:redstone_wall_torch"}
                    sides[name] = "side" if connect else "none"
                sides["power"] = state.to_block_state_identifier().split("power=")[1].split("]")[0]
                state = BlockState(state.id,**sides)
            region[p] = state
        return region


def build(kind, table):
    gate = Gate()
    x = 6
    inputs = [(2,2,1),(10,2,1)]
    if kind in ("xor","xnor"):
        inputs = [(2,2,7),(10,2,7)]
        for ix,_,iz in inputs:
            gate.lever(ix,iz)
            gate.repeater(ix,8,"south")
            gate.torch(ix,6,"north")
        for ix in range(2,11):
            gate.dust(ix,5,15-min(ix-2,10-ix))
            gate.dust(ix,9)
        gate.repeater(x,4,"north",True)
        gate.block(x,3,"stone")
        gate.torch(x,2,"north",False)
        for ix in range(6,15):
            if ix == 12: gate.repeater(ix,1,"east")
            else: gate.dust(ix,1)
        for z in range(2,12):
            if z == 7: gate.repeater(14,z,"south")
            else: gate.dust(14,z)
        for ix in range(7,14):
            if ix in (7,10): gate.repeater(ix,11,"west")
            else: gate.dust(ix,11)
        gate.repeater(x,10,"south")
        gate.block(x,11,"comparator",facing="north",mode="subtract",powered="false")
        gate.repeater(x,12,"south")
        end=12
    else:
        for ix,_,iz in inputs:
            gate.lever(ix,iz)
            if kind in ("and","nand"): gate.torch(ix,2,"south")
            else: gate.repeater(ix,2,"south")
        for ix in range(2,11): gate.dust(ix,3,15-min(ix-2,10-ix) if kind in ("and","nand") else 0)
        gate.repeater(x,4,"south",kind in ("and","nand"))
        end=4
    if kind in ("nor","and","xnor"):
        gate.block(x,end+1,"stone")
        gate.torch(x,end+2,"south",bool(table[0]))
        gate.repeater(x,end+3,"south",bool(table[0]))
        end+=3
    output = (x,1,end)
    lamp = (x,1,end+1)
    gate.block(x,end+1,"redstone_lamp",lit=str(bool(table[0])).lower())
    return gate, inputs, output, lamp


def main():
    DEST.mkdir(parents=True,exist_ok=True)
    with (ROOT/"gates-catalog.tsv").open("w",encoding="utf-8",newline="") as catalog, (ROOT/"gate-cases.tsv").open("w",encoding="utf-8",newline="") as cases:
        writer=csv.writer(catalog,delimiter="\t",lineterminator="\n")
        probes=csv.writer(cases,delimiter="\t",lineterminator="\n")
        for kind,(alias,title,table) in GATES.items():
            gate, inputs, output, lamp=build(kind,table)
            region=gate.region()
            stem=f"gate-{kind}"
            schematic=region.as_schematic(name=title,description="Vanilla logic gate, reference design adapted locally")
            schematic.save(str(DEST/(stem+".litematic")))
            bounds=list(zip(*gate.cells))
            anchor=tuple(min(v) if i==1 else (min(v)+max(v))//2 for i,v in enumerate(bounds))
            writer.writerow((f"redstone/{stem}.litematic","redstone",alias,*anchor))
            probes.writerow((stem,alias,*inputs[0],*inputs[1],*output,*lamp,"".join(str(bit) for bit in table)))
            counts=Counter(state.id.removeprefix("minecraft:") for state in gate.cells.values())
            ports=[dict(name=name,kind=purpose,x=pos[0],y=pos[1],z=pos[2],facing=facing)
                   for name,purpose,pos,facing in (("A","input",inputs[0],"north"),
                   ("B","input",inputs[1],"north"),("Full-strength output","output",output,"south"))]
            definition=dict(title=title,family="gates",source="Local build based on Computational Redstone",
                revision=REV,sourceUrl=f"https://github.com/Rektoooooo/computational-redstone/tree/{REV}/redstone-logic-gates",
                status="Pending Creative truth-table validation",dimensions=f"{region.width} × {region.height} × {region.length}",
                materials=", ".join(f"{n} {block.replace('_',' ')}" for block,n in counts.most_common(3)),
                materialCounts=dict(counts),truthTable=dict(zip(("00","01","10","11"),table)),ports=ports)
            (DEST/(stem+".component.json")).write_text(json.dumps(definition,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
            print(title, alias, definition["dimensions"])


if __name__ == "__main__": main()
