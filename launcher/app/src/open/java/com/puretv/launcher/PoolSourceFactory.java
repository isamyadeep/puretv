package com.puretv.launcher;

/** Picks this edition's pool source. Each flavor supplies its own. */
final class PoolSourceFactory {

    private PoolSourceFactory() {
    }

    static PoolSource create() {
        return new TmdbPoolSource();
    }
}
