package org.catalogueoflife.garrulus.store.type;

import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

/**
 * Maps a Map&lt;String,String&gt; to a two-dimensional text array of key/value pairs, so a flat jsonb object needs no
 * JSON library: write it as {@code jsonb_object(#{m, typeHandler=...})}, read it from
 * {@code array_agg(ARRAY[key, value])} over {@code jsonb_each_text(...)}. Keys come back in the map's order on write
 * (sorted) and in the array's order on read.
 */
public class StringPairsTypeHandler extends BaseTypeHandler<Map<String, String>> {

  @Override
  public void setNonNullParameter(PreparedStatement ps, int i, Map<String, String> parameter, JdbcType jdbcType)
      throws SQLException {
    String[][] pairs = new String[parameter.size()][];
    int n = 0;
    for (Map.Entry<String, String> e : new TreeMap<>(parameter).entrySet()) {
      pairs[n++] = new String[] {e.getKey(), e.getValue()};
    }
    ps.setArray(i, ps.getConnection().createArrayOf("text", pairs));
  }

  @Override
  public Map<String, String> getNullableResult(ResultSet rs, String columnName) throws SQLException {
    return toMap(rs.getArray(columnName));
  }

  @Override
  public Map<String, String> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
    return toMap(rs.getArray(columnIndex));
  }

  @Override
  public Map<String, String> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
    return toMap(cs.getArray(columnIndex));
  }

  private static Map<String, String> toMap(Array array) throws SQLException {
    if (array == null) {
      return null;
    }
    Map<String, String> m = new LinkedHashMap<>();
    // an empty array comes back one-dimensional (String[0]), a non-empty one as String[][]
    for (Object pair : (Object[]) array.getArray()) {
      String[] kv = (String[]) pair;
      m.put(kv[0], kv[1]);
    }
    return m;
  }
}
