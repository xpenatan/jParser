package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.FieldTest;
import demo.testlib.SampleValue;
import demo.testlib.TestDerived;
import demo.testlib.TestLib;
import demo.testlib.ValueArray;

public final class FieldCalls {
    public static void verify(TestLib api) {
        FieldTest fields = api.createFieldTest();
        try {
            TestDerived child = api.createTestDerived(2);
            try {
                SampleValue value = api.createSampleValue(19, 0);
                try {
                    check(fields.getInitial() == 0 && api.getLimit() == 2, "readonly fields");
                    fields.setRatio(-0.25f);
                    fields.setDistance(1.0000000000000002);
                    fields.setEnabled(false);
                    check(fields.getRatio() == -0.25f && fields.getDistance() == 1.0000000000000002 && !fields.getEnabled(), "primitive fields");
                    fields.setTitle("a\u0000\u03b2");
                    check(fields.getTitle().equals("a\u0000\u03b2"), "native string field");
                    String joined = fields.join("\u03b2", 10, "x");
                    check(fields.join("a\u0000b", -2, "").equals("a-2") && joined.equals("\u03b210x"), "terminated strings and stable results");
                    long pointer = api.getPointer(child);
                    fields.setOpaque(pointer);
                    fields.setWrapped(fields.getOpaque());
                    check(pointer != 0 && fields.getWrapped() == pointer, "opaque address");
                    fields.setWrapped(0);
                    check(fields.getWrapped() == 0 && fields.getOpaque() == pointer, "null address");
                    verifyIndexed(fields, value);
                    fields.setPoint(value);
                    fields.setLink(value);
                    value.setNumber(20);
                    SampleValue link = fields.getLink();
                    SampleValue view = fields.reference();
                    check(link.getNumber() == 20 && view.getNumber() == 19, "pointer and value fields");
                    fields.setLink(null);
                    check(fields.getLink() == null, "nullable field");
                    SampleValue copy = fields.getPoint();
                    try {
                        fields.mutate(42);
                        check(fields.getEnabled() && view.getNumber() == 42 && fields.constPointer().getNumber() == 42, "native field mutation");
                        check(!view.native_hasOwnership() && !link.native_hasOwnership(), "field references");
                        fields.dispose();
                        check(copy.native_hasOwnership() && copy.getNumber() == 19, "independent copy");
                    } finally {
                        copy.dispose();
                    }
                    check(value.getNumber() == 20, "external owner survived");
                } finally {
                    value.dispose();
                }
            } finally {
                child.dispose();
            }
        } finally {
            fields.dispose();
        }
        verifyNativeArray(api);
    }

    private static void verifyIndexed(FieldTest fields, SampleValue value) {
        fields.setBytes(0, (byte) -128);
        fields.setFlags(1, true);
        fields.setWeights(1, -2.5f);
        check(fields.getBytes(0) == -128 && fields.getFlags(1) && fields.getWeights(1) == -2.5f, "fixed primitive arrays");
        check(fields.getLinks(0) == null, "null array element");
        fields.setLinks(0, value);
        fields.setPoints(1, value);
        fields.getLinks(0).setNumber(33);
        SampleValue first = fields.getPoints(0);
        try {
            SampleValue copy = fields.getPoints(1);
            try {
                check(first.getNumber() == 3 && copy.getNumber() == 19 && value.getNumber() == 33, "object value and pointer arrays");
                copy.setNumber(11);
                for (int index : new int[]{-1, 2}) {
                    try {
                        fields.setPoints(index, value);
                        throw new RuntimeException("Invalid value write succeeded");
                    } catch (JParserException expected) {}
                    try {
                        fields.getLinks(index);
                        throw new RuntimeException("Invalid pointer read succeeded");
                    } catch (JParserException expected) {}
                }
                SampleValue again = fields.getPoints(1);
                try {
                    check(again.getNumber() == 19 && fields.getLinks(0).getNumber() == 33, "indexed storage changed after failed bounds check");
                } finally {
                    again.dispose();
                }
            } finally {
                copy.dispose();
            }
        } finally {
            first.dispose();
        }
        fields.setLinks(0, null);
        check(fields.getLinks(0) == null, "clear pointer array entry");
        value.setNumber(19);
    }

    private static void verifyNativeArray(TestLib api) {
        ValueArray values = api.createValueArray();
        try {
            SampleValue view = values.pointerAt(1);
            check(!view.native_hasOwnership(), "array element ownership");
            view.setNumber(93);
            check(values.at(1).getNumber() == 93, "inherited reference and pointer operators");
        } finally {
            values.dispose();
        }
    }

    private static void check(boolean condition, String test) {
        if (!condition) throw new IllegalStateException(test);
    }

    private FieldCalls() {}
}
