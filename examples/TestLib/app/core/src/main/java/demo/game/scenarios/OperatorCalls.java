package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.NestedOperand;
import demo.testlib.Operand;
import demo.testlib.TestGrandchild;
import demo.testlib.TestLib;

public final class OperatorCalls {
    public static void verify(TestLib api) {
        arithmetic(api);
        assignments(api);
        comparisons(api);
        NestedOperand child = api.createNestedOperand(9);
        try {
            check(child.plus(2) == 11 && child.scaled() == 27 && child.scaled(4) == 36, "inherited operator and defaults");
            check(child.getSlots(0) == 4 && child.getSlots(1) == 8, "initial slots");
            child.setSlots(0, 13);
            invalidIndex(child, -1);
            invalidIndex(child, 2);
            check(child.getSlots(0) == 13 && child.getSlots(1) == 8, "invalid writes changed slots");
        } finally {
            child.dispose();
        }
        TestGrandchild grandchild = api.createTestGrandchild(6);
        try {
            grandchild.add(1);
            check(grandchild.score() == 14 && api.readScore(grandchild) == 14, "second level of inheritance");
        } finally {
            grandchild.dispose();
        }
    }

    private static void arithmetic(TestLib api) {
        Operand value = api.createOperand(9);
        try {
            check(value.plus(2) == 11 && value.read() == 9, "+");
            check(value.minus(2) == 7 && value.read() == 9, "-");
            check(value.times(2) == 18 && value.read() == 9, "*");
            check(value.divide(2) == 4 && value.read() == 9, "/");
            check(value.modulo(2) == 1 && value.read() == 9, "%");
            check(value.bitAnd(2) == 0 && value.read() == 9, "&");
            check(value.bitOr(2) == 11 && value.read() == 9, "|");
            check(value.bitXor(2) == 11 && value.read() == 9, "^");
            check(value.leftShift(2) == 36 && value.read() == 9, "<<");
            check(value.rightShift(2) == 2 && value.read() == 9, ">>");
            check(value.at(2) == 11 && value.read() == 9, "[]");
        } finally {
            value.dispose();
        }
    }

    private static void assignments(TestLib api) {
        Operand value = api.createOperand(9);
        try {
            check(value.assign(2) == 2 && value.read() == 2, "=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.plusAssign(2) == 11 && value.read() == 11, "+=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.minusAssign(2) == 7 && value.read() == 7, "-=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.timesAssign(2) == 18 && value.read() == 18, "*=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.divideAssign(2) == 4 && value.read() == 4, "/=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.moduloAssign(2) == 1 && value.read() == 1, "%=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.andAssign(2) == 0 && value.read() == 0, "&=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.orAssign(2) == 11 && value.read() == 11, "|=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.xorAssign(2) == 11 && value.read() == 11, "^=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.leftAssign(2) == 36 && value.read() == 36, "<<=");
        } finally {
            value.dispose();
        }
        value = api.createOperand(9);
        try {
            check(value.rightAssign(2) == 2 && value.read() == 2, ">>=");
        } finally {
            value.dispose();
        }
    }

    private static void comparisons(TestLib api) {
        Operand value = api.createOperand(9);
        try {
            Operand zero = api.createOperand(0);
            try {
                check(value.equalTo(9) && !value.equalTo(2) && !value.notEqualTo(9) && value.notEqualTo(2), "equality");
                check(value.lessThan(10) && !value.lessThan(9) && value.greaterThan(8) && !value.greaterThan(9), "order");
                check(value.atMost(9) && !value.atMost(8) && value.atLeast(9) && !value.atLeast(10), "inclusive order");
                check(value.logicalAnd(1) && !value.logicalAnd(0) && value.logicalOr(0) && !zero.logicalOr(0), "logic");
                check(value.compareTo(10) == -1 && value.compareTo(9) == 0 && value.compareTo(1) == 1, "<=>");
                check(value.read() == 9 && zero.read() == 0, "comparison changed receiver");
            } finally {
                zero.dispose();
            }
        } finally {
            value.dispose();
        }
    }

    private static void invalidIndex(Operand value, int index) {
        try {
            value.getSlots(index);
            throw new RuntimeException("accepted invalid read");
        } catch (JParserException expected) {}
        try {
            value.setSlots(index, 5);
            throw new RuntimeException("accepted invalid write");
        } catch (JParserException expected) {}
    }

    private static void check(boolean valid, String operator) {
        if (!valid) throw new IllegalStateException("Operator check failed " + operator);
    }

    private OperatorCalls() {}
}
