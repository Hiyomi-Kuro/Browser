/*      Copyright (C) 2023 woheller69

        This program is free software: you can redistribute it and/or modify
        it under the terms of the GNU General Public License as published by
        the Free Software Foundation, either version 3 of the License, or
        (at your option) any later version.

        This program is distributed in the hope that it will be useful,
        but WITHOUT ANY WARRANTY; without even the implied warranty of
        MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
        GNU General Public License for more details.

        You should have received a copy of the GNU General Public License
        along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package com.kaori.browser.unit;

import android.content.Context;
import android.webkit.WebView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptsHelper;
import com.kaori.browser.userscript.BuiltInUserScripts;
import com.kaori.browser.userscript.UserScriptEngine;
import com.kaori.browser.userscript.UserScriptMatcher;
import com.kaori.browser.userscript.UserScriptRepository;

/** Compatibility facade for the userscript feature package. */
public final class ScriptUnit {
    private ScriptUnit() {
    }

    public static void initScripts(Context context) {
        UserScriptRepository repository = new UserScriptRepository(context);
        // Temporary disables last until the browser process restarts.
        repository.clearTemporaryDisablesOnce();
        UserScriptsHelper helper = new UserScriptsHelper(context);
        BuiltInUserScripts.ensureInstalled(context, helper);
        com.kaori.browser.userscript.UserScriptUpdateManager.scheduleAutoUpdate(context);
    }

    public static List<UserScript> findScriptsToExecute(Context context, String url, String type) {
        UserScriptRepository repository = new UserScriptRepository(context);
        if (!repository.isGlobalEnabled()) {
            return Collections.emptyList();
        }
        List<UserScript> matched = new ArrayList<>();
        for (UserScript script : repository.getAllScripts()) {
            if (!script.isActive() || script.isTempDisabled()) {
                continue;
            }
            if (type != null && !type.equals(script.getRunAt())) {
                continue;
            }
            if (UserScriptMatcher.matches(script, url)) {
                matched.add(script);
            }
        }
        Collections.sort(matched, Comparator.comparingInt(UserScript::getRank));
        return matched;
    }

    public static void executeScript(WebView view, String url, UserScript script) {
        UserScriptEngine.injectImmediately(view, url, script);
    }
}
