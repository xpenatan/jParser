package demo.game.scenarios;

import demo.testlib.SampleValue;
import demo.testlib.SampleValues;
import demo.testlib.TestLib;

public final class MemberCalls {
    public static void verify(TestLib api) {
        int before = api.liveSamples();
        SampleValue borrowed;
        double previousScale = api.getScale();
        try {
            SampleValues values = api.createSampleValues();
            try {
                SampleValue left = api.createSampleValue(10);
                try {
                    SampleValue right = api.createSampleValue(-1, 3);
                    try {
                        api.setScale(2.5);
                        check(api.getScale() == 2.5 && left.getNumber() == 17 && right.getInitial() == -1, "attributes and optional constructor");
                        check(api.sumObjects(new SampleValue[]{right, null, left, right}) == 21, "object pointer array");
                        check(left.adjusted() == 13 && left.adjusted(5) == 22, "optional instance method");
                        check(api.multiply(4) == 12 && api.multiply(4, -5) == -20, "optional static method");
                        int baseline = api.liveSamples();
                        verifyArithmetic(left, right);
                        check(api.liveSamples() == baseline, "owned arithmetic results were not released");
                        values.store(1, left);
                        borrowed = values.at(1);
                        left.setNumber(80);
                        check(borrowed.getNumber() == 17 && api.readBoth(left, borrowed) == 63, "copy and const reference");
                        SampleValue sum = borrowed.plus(right);
                        try {
                            check(sum.getNumber() == 19 && borrowed.getNumber() == 17, "owned operator result");
                            SampleValue alias = borrowed.addInPlace(right);
                            alias.setNumber(41);
                            check(borrowed.getNumber() == 41 && sum.getNumber() == 19, "operator reference result");
                        } finally {
                            sum.dispose();
                        }
                    } finally {
                        right.dispose();
                    }
                } finally {
                    left.dispose();
                }
            } finally {
                values.dispose();
            }
        } finally {
            api.setScale(previousScale);
        }
        check(api.liveSamples() == before, "sample values leaked");
        check(!borrowed.jParserAlive(), "object array element outlived its owner");
    }

    private static void verifyArithmetic(SampleValue left, SampleValue right) {
        SampleValue difference = left.minus(right);
        try {
            SampleValue product = left.times(right);
            try {
                SampleValue quotient = left.dividedBy(right);
                try {
                    check(difference.getNumber() == 15 && product.getNumber() == 34 && quotient.getNumber() == 8,
                            "arithmetic operator value results");
                    difference.subtractInPlace(right).multiplyInPlace(right).divideInPlace(right);
                    check(difference.getNumber() == 13 && left.getNumber() == 17 && right.getNumber() == 2,
                            "compound assignment returns the same native object");
                } finally {
                    quotient.dispose();
                }
            } finally {
                product.dispose();
            }
        } finally {
            difference.dispose();
        }
    }

    private static void check(boolean condition, String scenario) {
        if (!condition) throw new IllegalStateException("Member binding failed: " + scenario);
    }

    private MemberCalls() {}
}
