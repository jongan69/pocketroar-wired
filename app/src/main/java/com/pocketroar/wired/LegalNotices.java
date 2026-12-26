package com.pocketroar.wired;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.AssetManager;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import org.json.JSONObject;

/** Read only the app's bundled legal resources. No WebView, network or storage access. */
final class LegalNotices {
    private static final int LIMIT=1_048_576;
    private LegalNotices() {}
    static String read(AssetManager assets,String path) throws IOException {
        if (!path.startsWith("legal/") || path.contains("..")) throw new IOException("Invalid legal resource");
        try(var in=assets.open(path);var out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[8192];int n;
            while((n=in.read(buffer))!=-1) {
                if(out.size()+n>LIMIT)throw new IOException("Oversized legal resource");
                out.write(buffer,0,n);
            }
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static void staticLicensePaths(AssetManager assets,String path,ArrayList<String> titles,ArrayList<String> paths) throws IOException {
        String[] entries=assets.list(path);
        if(entries==null)return;
        if(entries.length==0) {
            titles.add(path.substring("legal/licenses/".length()));paths.add(path);return;
        }
        Arrays.sort(entries);
        for(String child:entries)staticLicensePaths(assets,path+"/"+child,titles,paths);
    }
    static void open(Activity activity) {
        try {
            AssetManager assets=activity.getAssets();
            ArrayList<String> titles=new ArrayList<>(),paths=new ArrayList<>();
            titles.add("Third-party overview");paths.add("legal/THIRD_PARTY_NOTICES.md");
            titles.add("Corresponding native source & relink");paths.add("legal/licenses/LOCAL-SOURCE-AND-RELINK.txt");
            titles.add("Recipient rebuild instructions");paths.add("legal/RECIPIENT_NATIVE_REBUILD.md");
            titles.add("Exact runtime component and notice inventory");paths.add("legal/runtime/index.json");
            titles.add("Original project license");paths.add("legal/LICENSE");
            staticLicensePaths(assets,"legal/licenses",titles,paths);
            // Show each distinct original notice once; the index maps every original
            // source artifact/entry to its exact deduplicated text SHA.
            var entries=new JSONObject(read(assets,"legal/runtime/index.json")).getJSONArray("components");
            LinkedHashMap<String,String> labels=new LinkedHashMap<>();
            for(int i=0;i<entries.length();i++) {
                var component=entries.getJSONObject(i);
                var artifacts=component.getJSONArray("artifacts");
                for(int j=0;j<artifacts.length();j++) {
                    var notices=artifacts.getJSONObject(j).getJSONArray("notices");
                    for(int k=0;k<notices.length();k++) {
                        var n=notices.getJSONObject(k);
                        labels.putIfAbsent(n.getString("sha256"),component.getString("coordinate")+" · "+n.getString("entry"));
                    }
                }
            }
            for(var entry:labels.entrySet()) {
                if(!entry.getKey().matches("[a-f0-9]{64}"))throw new IOException("Unexpected notice identifier");
                titles.add(entry.getValue());paths.add("legal/runtime/texts/"+entry.getKey()+".txt");
            }
            new AlertDialog.Builder(activity).setTitle("Open-source notices")
                .setItems(titles.toArray(new String[0]),(d,which)->showText(activity,titles.get(which),paths.get(which)))
                .setNegativeButton("Close",null).show();
        }catch(Exception e){new AlertDialog.Builder(activity).setTitle("Open-source notices")
            .setMessage("Bundled notices could not be opened. See github.com/jongan69/pocketroar-wired.")
            .setPositiveButton("Close",null).show();}
    }
    private static void showText(Activity a,String title,String path) {
        try {
            var text=new TextView(a);text.setPadding(24,16,24,16);text.setTextIsSelectable(true);
            text.setText(read(a.getAssets(),path));
            var scroll=new ScrollView(a);scroll.addView(text);
            new AlertDialog.Builder(a).setTitle(title).setView(scroll)
                .setPositiveButton("Close",null).setNeutralButton("All notices",(d,w)->open(a)).show();
        }catch(IOException e){new AlertDialog.Builder(a).setTitle(title).setMessage("Notice unavailable")
            .setPositiveButton("Close",null).show();}
    }
}
