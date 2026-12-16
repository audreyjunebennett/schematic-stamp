import assert from "node:assert/strict";
import { afterEach, describe, it } from "node:test";
import { unzipSync, strFromU8 } from "fflate";
import { buildPack, licenceMix, licenceOf, type SourceInfo } from "./sharePack";

const sources: Record<string, SourceInfo> = {
  pack: { name: "Fantasy House Pack", licence: "purchased", kind: "bought" },
  repo: { name: "Drawn in this repository", licence: "CC0", kind: "ours" },
  video: { name: "Elevators drawn from a video", licence: "our own drawings, included with credit", kind: "ours" },
  cubiq: { name: "Cubiq circuit library", licence: "none stated", kind: "unlicensed" },
  friend: { name: "A friend's world", licence: "", kind: "private" },
};

describe("licenceOf", () => {
  it("names the licence rather than how the stamp was got", () => {
    assert.equal(licenceOf("pack", sources).short, "Personal use");
    assert.equal(licenceOf("cubiq", sources).short, "All rights reserved");
    assert.equal(licenceOf("friend", sources).short, "Private");
    assert.equal(licenceOf("video", sources).short, "Free, credit");
  });

  it("shows a named open licence as itself", () => {
    assert.equal(licenceOf("repo", sources).short, "CC0");
    assert.equal(licenceOf("repo", sources).tiny, "CC0");
    const ccBy = { x: { name: "X", licence: "CC BY 4.0", kind: "ours" as const } };
    assert.equal(licenceOf("x", ccBy).short, "CC BY 4.0");
  });

  it("has a shorter form for picture tiles", () => {
    assert.equal(licenceOf("pack", sources).tiny, "Personal");
    assert.equal(licenceOf("cubiq", sources).tiny, "Reserved");
  });

  it("explains the licence and names the source in the tooltip", () => {
    const { title } = licenceOf("cubiq", sources);
    assert.match(title, /maker keeps all rights/);
    assert.match(title, /Cubiq circuit library/);
  });

  it("says Unknown for a stamp with no recorded source", () => {
    assert.equal(licenceOf(undefined, sources).short, "Unknown");
    assert.equal(licenceOf("missing", sources).kind, "unknown");
    assert.equal(licenceOf("pack", undefined).kind, "unknown");
  });
});

describe("licenceMix", () => {
  it("counts picked stamps by licence for the Share bar", () => {
    const mix = licenceMix(["pack", "pack", "cubiq", undefined], sources);
    assert.deepEqual([...mix], [["Personal use", 2], ["All rights reserved", 1], ["Unknown", 1]]);
  });
});

describe("buildPack", () => {
  const realFetch = globalThis.fetch;
  afterEach(() => {
    globalThis.fetch = realFetch;
  });

  it("zips each stamp's schematic and stamp.json with credits naming maker and licence", async () => {
    const files: Record<string, string | Uint8Array<ArrayBuffer>> = {
      "/s/a/schematic.schem": new Uint8Array([1, 2, 3]),
      "/s/a/stamp.json": JSON.stringify({ author: "Audrey", source: "her world" }),
      "/s/b/schematic.schem": new Uint8Array([4]),
    };
    globalThis.fetch = (async (url: string) => {
      const body = files[url];
      return body === undefined ? new Response(null, { status: 404 }) : new Response(body);
    }) as typeof fetch;
    const progress: number[] = [];
    const blob = await buildPack(
      [
        { id: "a", category: "houses", name: "Cosy Cottage", schem: "/s/a/schematic.schem", src: "pack" },
        { id: "b", category: "redstone", name: "AND gate", schem: "/s/b/schematic.schem", src: "repo" },
      ],
      sources,
      (done) => progress.push(done),
    );
    const zip = unzipSync(new Uint8Array(await blob.arrayBuffer()));
    assert.deepEqual([...zip["stamps/houses/a/schematic.schem"]], [1, 2, 3]);
    assert.ok(zip["stamps/houses/a/stamp.json"]);
    assert.ok(zip["stamps/redstone/b/schematic.schem"]);
    assert.equal(zip["stamps/redstone/b/stamp.json"], undefined);
    const credits = strFromU8(zip["CREDITS.txt"]);
    assert.match(credits, /houses\/a {2}Cosy Cottage\n {2}by Audrey\n {2}from her world\n {2}Personal use:/);
    assert.match(credits, /redstone\/b {2}AND gate\n {2}CC0:/);
    assert.deepEqual(progress.sort(), [1, 2]);
  });
});
