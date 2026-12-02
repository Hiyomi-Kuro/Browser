package com.kaori.browser.fragment;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceManager;

import com.kaori.browser.activity.Whitelist_Cookie;
import com.kaori.browser.activity.Whitelist_Javascript;
import com.kaori.browser.R;
import com.kaori.browser.activity.Whitelist_DOM;
import com.kaori.browser.browser.AdBlock;
import com.kaori.browser.browser.BannerBlock;
import com.kaori.browser.browser.DesktopSiteRules;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class Fragment_settings_Start extends PreferenceFragmentCompat implements SharedPreferences.OnSharedPreferenceChangeListener{

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {

        setPreferencesFromResource(R.xml.preference_start, rootKey);

        initSummary(getPreferenceScreen());

        Preference sp_ad_block = findPreference("sp_ad_block");
        assert sp_ad_block != null;
        sp_ad_block.setSummary(AdBlock.getHostsDate(getContext()));

        Preference start_java = findPreference("start_java");
        assert start_java != null;
        start_java.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), Whitelist_Javascript.class);
            requireActivity().startActivity(intent);
            return false;
        });
        Preference start_cookie = findPreference("start_cookie");
        assert start_cookie != null;
        start_cookie.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), Whitelist_Cookie.class);
            requireActivity().startActivity(intent);
            return false;
        });
        Preference start_dom = findPreference("start_dom");
        assert start_dom != null;
        start_dom.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), Whitelist_DOM.class);
            requireActivity().startActivity(intent);
            return false;
        });
        Preference desktopSites = findPreference("desktop_sites_manager");
        if (desktopSites != null) {
            desktopSites.setOnPreferenceClickListener(preference -> {
                showDesktopSitesDialog();
                return true;
            });
        }

    }

    private void initSummary(Preference p) {
        if (p instanceof PreferenceGroup) {
            PreferenceGroup pGrp = (PreferenceGroup) p;
            for (int i = 0; i < pGrp.getPreferenceCount(); i++) {
                initSummary(pGrp.getPreference(i));
            }
        } else {
            updatePrefSummary(p);
        }
    }

    private void updatePrefSummary(Preference p) {
        if (p instanceof ListPreference) {
            ListPreference listPref = (ListPreference) p;
            p.setSummary(listPref.getEntry());
        }
        if (p instanceof EditTextPreference) {
            EditTextPreference editTextPref = (EditTextPreference) p;
                if (p.getSummaryProvider()==null)   p.setSummary(editTextPref.getText());
        }
    }

    @Override
    public void onSharedPreferenceChanged(final SharedPreferences sp, String key) {
        if (key.equals("ab_hosts") || key.equals("sp_ad_block") || key.equals("customHostListSwitch") || key.equals("sp_custom_host_list") ) {
            AdBlock.downloadHosts(getActivity());
        } else if (key.equals("sp_deny_cookie_banners")) {
            if (sp.getBoolean("sp_deny_cookie_banners",false)) BannerBlock.downloadBanners(getActivity());
//        } else if (key.equals("sp_userAgent") ||
//                key.equals("userAgentSwitch")) {  // not needed ??
//            sp.edit().putInt("restart_changed", 1).apply();  // maybe needed for future preferences
        }
        updatePrefSummary(findPreference(key));
    }

    @Override
    public void onResume() {
        super.onResume();
        getPreferenceScreen().getSharedPreferences().registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onPause() {
        super.onPause();
        getPreferenceScreen().getSharedPreferences().unregisterOnSharedPreferenceChangeListener(this);
    }

    private void showDesktopSitesDialog() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(requireContext());
        List<String> sites = new ArrayList<>(DesktopSiteRules.getConfiguredSites(preferences));
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.setting_title_desktop_sites)
                .setPositiveButton(R.string.setting_desktop_sites_add,
                        (dialog, which) -> showAddDesktopSiteDialog())
                .setNegativeButton(android.R.string.cancel, null);
        if (sites.isEmpty()) {
            builder.setMessage(R.string.setting_desktop_sites_empty);
        } else {
            builder.setItems(sites.toArray(new String[0]), (dialog, which) -> {
                String site = sites.get(which);
                dialog.dismiss();
                confirmRemoveDesktopSite(site);
            });
        }
        builder.show();
    }

    private void confirmRemoveDesktopSite(String site) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.setting_desktop_sites_remove_title)
                .setMessage(getString(R.string.setting_desktop_sites_remove_message, site))
                .setPositiveButton(R.string.menu_delete, (dialog, which) -> {
                    SharedPreferences preferences = PreferenceManager
                            .getDefaultSharedPreferences(requireContext());
                    Set<String> sites = new LinkedHashSet<>(
                            DesktopSiteRules.getConfiguredSites(preferences));
                    sites.remove(site);
                    DesktopSiteRules.saveConfiguredSites(preferences, sites);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAddDesktopSiteDialog() {
        EditText input = new EditText(requireContext());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint(R.string.setting_desktop_sites_input_hint);
        int horizontalPadding = (int) (24 * getResources().getDisplayMetrics().density);
        input.setPadding(horizontalPadding, input.getPaddingTop(),
                horizontalPadding, input.getPaddingBottom());

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.setting_desktop_sites_add_title)
                .setMessage(R.string.setting_desktop_sites_input_message)
                .setView(input)
                .setPositiveButton(R.string.setting_desktop_sites_add, (dialog, which) -> {
                    String site = DesktopSiteRules.normalizeSite(input.getText().toString());
                    if (site == null) {
                        Toast.makeText(requireContext(), R.string.setting_desktop_sites_invalid,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    SharedPreferences preferences = PreferenceManager
                            .getDefaultSharedPreferences(requireContext());
                    Set<String> sites = new LinkedHashSet<>(
                            DesktopSiteRules.getConfiguredSites(preferences));
                    if (!sites.add(site)) {
                        Toast.makeText(requireContext(),
                                getString(R.string.setting_desktop_sites_duplicate, site),
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    DesktopSiteRules.saveConfiguredSites(preferences, sites);
                    Toast.makeText(requireContext(),
                            getString(R.string.setting_desktop_sites_added, site),
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
