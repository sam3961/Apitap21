package com.apitap.app.model.preferences;

import android.content.Context;
import android.content.SharedPreferences;

import com.apitap.app.model.Constants;
import com.apitap.app.model.chat.AiChatStorage;

/**
 * Created by ashok-kumar on 9/1/16.
 */
public class ATPreferences {

    public static String readString(Context context,String key){
        return getPreference(context).getString(key,"");
    }

    private static SharedPreferences getPreference(Context context){
       return context.getSharedPreferences("AT_PREF", Context.MODE_PRIVATE);
    }

    public static void putString(Context context,String key,String value){
        if (Constants.KEY_USERID.equals(key)) {
            String oldUserId = readString(context, key);
            if (oldUserId != null && !oldUserId.isEmpty()
                    && !oldUserId.equals(value)) AiChatStorage.clearForAccountChange();
        }
        getPreference(context).edit().putString(key,value).apply();
    }
    public static void putInt(Context context,String key,Integer value){
        getPreference(context).edit().putInt(key,value).commit();
    }

    public static void putBoolean(Context context,String key,boolean value){
        getPreference(context).edit().putBoolean(key,value).commit();
    }

    public static String getString(Context context , String key , String value){
        return  getPreference(context).getString(key,value);
    }
    public static Integer getInt(Context context , String key , Integer value){
        return  getPreference(context).getInt(key,value);
    }
    public static boolean readBoolean(Context context,String key){
        return getPreference(context).getBoolean(key,false);
    }
    public static void clearPref(Context context,String key){
        if (Constants.KEY_USERID.equals(key) && !readString(context, key).isEmpty())
            AiChatStorage.clearForAccountChange();
        getPreference(context).edit().remove(key).apply();
    }
    public static void clearAllPref(Context context){
        if (!readString(context, Constants.KEY_USERID).isEmpty())
            AiChatStorage.clearForAccountChange();
        getPreference(context).edit().clear().commit();
    }
}
