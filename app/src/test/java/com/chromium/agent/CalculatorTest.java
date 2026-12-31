package com.chromium.agent;
import org.junit.Test;
import static org.junit.Assert.*;
public class CalculatorTest {
    @Test public void respectsPrecedence() {
        assertEquals(7.0, Calculator.eval("1+2*3"), 0.0001);
    }
    @Test public void supportsParenthesesAndPower() {
        assertEquals(12.0, Calculator.eval("(8-2)^2/3"), 0.0001);
    }
    @Test public void supportsUnaryAndModulo() {
        assertEquals(-1.0, Calculator.eval("-8%7"), 0.0001);
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsTrailingCode() {
        Calculator.eval("1+2; Runtime.exec()");
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsInfiniteResults() {
        Calculator.eval("1/0");
    }
}
