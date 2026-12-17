package demo;

public class Outer {
    public int outerField = 1;

    public void outerMethod(String s) {}

    public int overloaded(int value) { return value; }

    public String overloaded(String value) { return value; }

    public static class Nested {
        public void nestedMethod() {}
    }

    public class Inner {
        public int innerField;
        public void innerMethod() {}
    }
}
