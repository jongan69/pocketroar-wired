package com.pocketroar.wired;

/** Only valid private-lab fixtures are prefilled. Never stores provider secrets. */
record LabDefaults(String server,String key) {
    static LabDefaults validated(boolean debug,String server,String key) {
        if (!debug) return null;
        try {
            StreamPolicy.endpoint(StreamPolicy.Mode.LAB,server,key,true);
            return new LabDefaults(server,key);
        } catch (IllegalArgumentException e) { return null; }
    }
}
