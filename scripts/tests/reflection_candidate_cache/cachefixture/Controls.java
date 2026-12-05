package cachefixture;

import java.util.ArrayList;
import java.util.List;

/** Synthetic, non-Android controls. No filesystem, network, or sending APIs. */
public final class Controls {
    private Controls() {}

    public interface ClickListener { void onClick(Button button); }

    public static final class Shape {
        public int color;
        public float radius;
        public void setColor(int color) { this.color = color; }
        public void setCornerRadius(float radius) { this.radius = radius; }
    }

    public static final class Paint {
        public boolean bold;
        public void setFakeBoldText(boolean bold) { this.bold = bold; }
    }

    public static final class LayoutParams {
        public final int width, height;
        public int left, top, right, bottom;
        public LayoutParams(int width, int height) { this.width = width; this.height = height; }
        public void setMargins(int left, int top, int right, int bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
    }

    // An inherited method surface makes repeated getMethods/getDeclaredMethods
    // meaningful without pretending that a desktop fixture renders Android UI.
    public static class ViewRoot {
        public String text;
        public Object tag;
        public Shape background;
        public LayoutParams layout;
        public final Paint paint = new Paint();
        public int color, resourceText, left, top, right, bottom;
        public float textSize, elevation;
        public Object animator;
        public void setText(String text) { this.text = text; }
        public void setText(CharSequence text) { this.text = text.toString(); }
        public void setText(int resource) { resourceText = resource; text = "resource:" + resource; }
        public void setTextColor(int color) { this.color = color; }
        public void setTextSize(float size) { textSize = size; }
        public Paint getPaint() { return paint; }
        public void setBackground(Shape shape) { background = shape; }
        public void setBackground(Object shape) { throw new AssertionError("generic background overload selected"); }
        public void setStateListAnimator(Object animator) { this.animator = animator; }
        public void setElevation(float elevation) { this.elevation = elevation; }
        public void setLayoutParams(LayoutParams layout) { this.layout = layout; }
        public void setTag(Object tag) { this.tag = tag; }
        public Object getTag() { return tag; }
        public void setPadding(int left, int top, int right, int bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
        public int inherited00() { return 0; }
        public int inherited01() { return 1; }
        public int inherited02() { return 2; }
        public int inherited03() { return 3; }
        public int inherited04() { return 4; }
        public int inherited05() { return 5; }
        public int inherited06() { return 6; }
        public int inherited07() { return 7; }
        public int inherited08() { return 8; }
        public int inherited09() { return 9; }
        public int inherited10() { return 10; }
        public int inherited11() { return 11; }
        public int inherited12() { return 12; }
        public int inherited13() { return 13; }
        public int inherited14() { return 14; }
        public int inherited15() { return 15; }
        public int inherited16() { return 16; }
        public int inherited17() { return 17; }
        public int inherited18() { return 18; }
        public int inherited19() { return 19; }
        public int inherited20() { return 20; }
        public int inherited21() { return 21; }
        public int inherited22() { return 22; }
        public int inherited23() { return 23; }
        private String inheritedPrivate(String value) { return "private:" + value; }
    }

    public static class ViewMiddle extends ViewRoot {
        public String inherited24() { return "24"; }
        public String inherited25() { return "25"; }
        public String inherited26() { return "26"; }
        public String inherited27() { return "27"; }
        public String inherited28() { return "28"; }
        public String inherited29() { return "29"; }
        public String inherited30() { return "30"; }
        public String inherited31() { return "31"; }
        public String inherited32() { return "32"; }
        public String inherited33() { return "33"; }
        public String inherited34() { return "34"; }
        public String inherited35() { return "35"; }
    }

    public static final class Button extends ViewMiddle {
        public String description;
        public ClickListener listener;
        public Button() {}
        public Button(String text) { setText(text); }
        public Button(CharSequence text) { setText(text); }
        public void setDescription(String description) { this.description = description; }
        public void setOnClickListener(ClickListener listener) { this.listener = listener; }
        public void click() { if (listener == null) throw new AssertionError("missing listener"); listener.onClick(this); }
        public int local00() { return 0; }
        public int local01() { return 1; }
        public int local02() { return 2; }
        public int local03() { return 3; }
        public int local04() { return 4; }
        public int local05() { return 5; }
        public int local06() { return 6; }
        public int local07() { return 7; }
        public int local08() { return 8; }
        public int local09() { return 9; }
        public int local10() { return 10; }
        public int local11() { return 11; }
    }

    public static final class Container extends ViewRoot {
        public final List<Button> children = new ArrayList<>();
        public void removeAllViews() { children.clear(); }
        public void addView(Button button) { children.add(button); }
        public void addView(Object button) { throw new AssertionError("generic addView overload selected"); }
        public Button getChildAt(int index) { return children.get(index); }
        public int getChildCount() { return children.size(); }
    }

    public static final class Sink {
        public final List<String> clicks = new ArrayList<>();
        public void record(Button button) { clicks.add(button.getTag() + "|" + button.text); }
    }
}
