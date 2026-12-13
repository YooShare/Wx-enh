package fixture;

public final class LoaderItem {
    public int id;
    public String title;
    public String subtitle;
    public int icon;
    public int flags;
    public LoaderItem(int id, String title, String subtitle, int icon, int flags) {
        this.id = id; this.title = title; this.subtitle = subtitle; this.icon = icon; this.flags = flags;
    }
}
