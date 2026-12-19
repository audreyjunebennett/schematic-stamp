import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  addCollection,
  checkCollectionName,
  collectionId,
  collectionIdOf,
  collectionTab,
  collectionsHolding,
  readCollections,
  removeCollection,
  renameCollection,
  setMember,
  writeCollections,
} from "./collections";

describe("collections", () => {
  it("makes short unique ids from names", () => {
    assert.equal(collectionId("Castle build!", []), "castle-build");
    assert.equal(collectionId("Castle build", ["castle-build"]), "castle-build-2");
    assert.equal(collectionId("Castle build", ["castle-build", "castle-build-2"]), "castle-build-3");
    assert.equal(collectionId("★★", []), "collection");
  });

  it("turns ids into navigation tabs and back", () => {
    assert.equal(collectionTab("clocks"), "c:clocks");
    assert.equal(collectionIdOf("c:clocks"), "clocks");
    assert.equal(collectionIdOf("redstone"), null);
    assert.equal(collectionIdOf("favorites"), null);
  });

  it("checks names: not empty, not too long, not taken (any case)", () => {
    const { list } = addCollection([], "Clocks");
    assert.equal(checkCollectionName("  ", list), "Give it a name");
    assert.equal(checkCollectionName("x".repeat(41), list), "Keep it under 40 letters");
    assert.equal(checkCollectionName("clocks", list), "You already have one called that");
    assert.equal(checkCollectionName("clocks", list, list[0].id), null, "renaming to its own name is fine");
    assert.equal(checkCollectionName("Farms", list), null);
  });

  it("adds, renames, fills and removes", () => {
    let { list, made } = addCollection([], " Castle build ", ["a", "a", "b"]);
    assert.deepEqual(made, { id: "castle-build", name: "Castle build", ids: ["a", "b"] });
    list = setMember(list, made.id, "c");
    list = setMember(list, made.id, "a");
    assert.deepEqual(list[0].ids, ["b", "c"], "no value flips membership");
    list = setMember(list, made.id, "c", true);
    assert.deepEqual(list[0].ids, ["b", "c"], "true keeps a member");
    list = renameCollection(list, made.id, "Keep");
    assert.equal(list[0].name, "Keep");
    assert.deepEqual(collectionsHolding(list, "b").map((item) => item.id), ["castle-build"]);
    assert.deepEqual(removeCollection(list, made.id), []);
  });

  it("reads back what it wrote and ignores broken storage", () => {
    const store = new Map<string, string>();
    const storage = { getItem: (key: string) => store.get(key) ?? null, setItem: (key: string, value: string) => void store.set(key, value) };
    const { list } = addCollection([], "Clocks", ["x"]);
    writeCollections(list, storage);
    assert.deepEqual(readCollections(storage), list);
    store.set("stamp-book:collections", "{not json");
    assert.deepEqual(readCollections(storage), []);
    store.set("stamp-book:collections", JSON.stringify([{ id: 1 }, { id: "ok", name: "Ok", ids: ["a", 2] }]));
    assert.deepEqual(readCollections(storage), [{ id: "ok", name: "Ok", ids: ["a"] }]);
  });
});
