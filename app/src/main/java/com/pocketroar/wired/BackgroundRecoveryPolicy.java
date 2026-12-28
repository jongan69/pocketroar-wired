package com.pocketroar.wired;
/** No USB permission request while Studio is not visibly resumed. */
final class BackgroundRecoveryPolicy {
    static boolean canStage(boolean visible,boolean exactUsbPermission){return visible||exactUsbPermission;}
    private BackgroundRecoveryPolicy(){}
}
