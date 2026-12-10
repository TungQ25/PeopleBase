package com.peoplebase.api.payroll.mapping;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.usertype.UserType;

/** PostgreSQL reports payroll_vnd/payroll_vnd_delta as DISTINCT; SQL retains their value constraints. */
public final class PayrollMoneyType implements UserType<BigDecimal> {
    @Override public int getSqlType() { return Types.DISTINCT; }
    @Override public Class<BigDecimal> returnedClass() { return BigDecimal.class; }
    @Override public BigDecimal deepCopy(BigDecimal value) { return value; }
    @Override public boolean isMutable() { return false; }

    @Override
    public BigDecimal nullSafeGet(ResultSet result, int position, WrapperOptions options) throws SQLException {
        return result.getBigDecimal(position);
    }

    @Override
    public void nullSafeSet(PreparedStatement statement, BigDecimal value, int index, WrapperOptions options) throws SQLException {
        if (value == null) statement.setNull(index, Types.NUMERIC);
        else statement.setBigDecimal(index, value);
    }
}
