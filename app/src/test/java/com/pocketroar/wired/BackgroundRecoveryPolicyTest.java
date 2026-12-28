package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class BackgroundRecoveryPolicyTest {
    @Test public void backgroundRequiresExactExistingGrant(){assertFalse(BackgroundRecoveryPolicy.canStage(false,false));assertTrue(BackgroundRecoveryPolicy.canStage(false,true));assertTrue(BackgroundRecoveryPolicy.canStage(true,false));}
}
