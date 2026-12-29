package com.pocketroar.wired;
/** Identity-only monitor lease; does not retain an Activity or Surface. Main looper only. */
final class PreviewOwnership {
    private Object owner;
    boolean isOwner(Object token){return token!=null && token==owner;}
    void attach(Object token){if(token==null)throw new IllegalArgumentException("No preview token");owner=token;}
    boolean detach(Object token){if(!isOwner(token))return false;owner=null;return true;}
    void clear(){owner=null;}
}
