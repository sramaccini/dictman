package com.logicwarez.dictman.cache;

/** Implemented by distributed caches with a local near cache, to expose its metrics. */
public interface HasNearCache {

    LocalDictionaryCache nearCache();
}
