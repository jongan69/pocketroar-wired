package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class LabDefaultsTest {
    @Test public void allowsOnlyDebugPrivateFixture() {
        String local="rtmp://127.0.0.1:19355/live";
        assertNotNull(LabDefaults.validated(true,local,"wired-test"));
        assertNull(LabDefaults.validated(false,local,"wired-test"));
        assertNull(LabDefaults.validated(true,"rtmps://example.com/live","wired-test"));
        assertNull(LabDefaults.validated(true,"rtmp://192.168.1.7","wired-test"));
        assertNull(LabDefaults.validated(true,local,""));
    }
}
