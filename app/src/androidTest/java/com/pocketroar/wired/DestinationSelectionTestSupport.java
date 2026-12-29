package com.pocketroar.wired;

import android.widget.Spinner;

/** Select by visible profile identity, not brittle spinner index/count. */
final class DestinationSelectionTestSupport {
    static Spinner platform(MainActivity activity) {
        Spinner result = activity.findViewById(R.id.stream_destination);
        if (result == null) throw new AssertionError("Destination picker missing");
        return result;
    }
    static void choose(Spinner spinner,String label) {
        for (int i=0;i<spinner.getCount();i++) if(label.equals(spinner.getItemAtPosition(i))) {
            spinner.setSelection(i);
            return;
        }
        throw new AssertionError("Destination not offered: " + label);
    }
    private DestinationSelectionTestSupport() {}
}
