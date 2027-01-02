package com.base13.sudasa.app;

import java.util.List;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import com.base13.sudasa.core.news.NewsService.Site;

/** The news websites that are open, each in its own tab of one browser. */
final class BrowserPage implements Page {

    private final MainWindow window;
    private final TabPane tabs = new TabPane();

    BrowserPage(MainWindow window) {
        this.window = window;
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        tabs.getSelectionModel().selectedItemProperty().addListener((o, a, now) -> { if (now != null) browser(now).begin(); });
        tabs.getTabs().addListener((javafx.collections.ListChangeListener<Tab>) c -> {
            while (c.next()) c.getRemoved().forEach(t -> browser(t).close());
        });
    }

    TabPane root() { return tabs; }
    SafeBrowser shown() { return browser(tabs.getSelectionModel().getSelectedItem()); }

    private static SafeBrowser browser(Tab tab) { return (SafeBrowser) tab.getProperties().get(SafeBrowser.class); }

    /** Opens the websites and shows the first. With {@code only}, the others that were open are closed. */
    void open(List<Site> sites, boolean only) {
        Tab first = null;
        List<Tab> wanted = new java.util.ArrayList<>();
        for (Site s : sites) {
            Tab tab = tabs.getTabs().stream().filter(t -> s.equals(t.getUserData())).findFirst().orElse(null);
            if (tab == null) {
                SafeBrowser browser = new SafeBrowser(s.url(), window::openLink);
                tab = new Tab(s.title(), browser.root());
                tab.setUserData(s);
                tab.getProperties().put(SafeBrowser.class, browser);
                // The selection is made below, so that only the website that is looked at is loaded.
                tabs.getTabs().add(tab);
            }
            wanted.add(tab);
            if (first == null) first = tab;
        }
        if (first != null) tabs.getSelectionModel().select(first);
        if (only) tabs.getTabs().removeIf(t -> !wanted.contains(t));
    }

    @Override public void refresh() { }

    @Override public void closed() { tabs.getTabs().forEach(t -> browser(t).close()); }
}
