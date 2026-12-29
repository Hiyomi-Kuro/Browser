package com.kaori.browser.database;

/** A named @resource entry declared by a userscript. */
public class UserScriptResource {
    public final String name;
    public final String url;

    public UserScriptResource(String name, String url) {
        this.name = name;
        this.url = url;
    }
}
