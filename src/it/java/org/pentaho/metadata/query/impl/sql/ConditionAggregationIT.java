/*! ******************************************************************************
 *
 * Pentaho
 *
 * Copyright (C) 2024 - 2026 by Pentaho Canada Inc. : http://www.pentaho.com
 *
 * Use of this software is governed by the Business Source License included
 * in the LICENSE.TXT file.
 *
 * Change Date: 2030-06-15
 ******************************************************************************/

package org.pentaho.metadata.query.impl.sql;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.pentaho.di.core.KettleClientEnvironment;
import org.pentaho.di.core.database.DatabaseMeta;
import org.pentaho.metadata.model.Category;
import org.pentaho.metadata.model.LogicalColumn;
import org.pentaho.metadata.model.LogicalModel;
import org.pentaho.metadata.model.LogicalRelationship;
import org.pentaho.metadata.model.LogicalTable;
import org.pentaho.metadata.model.SqlPhysicalColumn;
import org.pentaho.metadata.model.SqlPhysicalModel;
import org.pentaho.metadata.model.SqlPhysicalTable;
import org.pentaho.metadata.model.concept.types.AggregationType;
import org.pentaho.metadata.model.concept.types.DataType;
import org.pentaho.metadata.model.concept.types.RelationshipType;
import org.pentaho.metadata.model.concept.types.TargetColumnType;
import org.pentaho.metadata.model.concept.types.TargetTableType;
import org.pentaho.metadata.query.model.CombinationType;
import org.pentaho.metadata.query.model.Constraint;
import org.pentaho.metadata.query.model.Order;
import org.pentaho.metadata.query.model.Selection;
import org.pentaho.pms.core.exception.PentahoMetadataException;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** CWBA-529: a condition is on the aggregation it names, whether or not the column lists it. Checked with SQL. */
public class ConditionAggregationIT {
  private static final List<AggregationType> ALL = Arrays.asList( AggregationType.NONE, AggregationType.SUM,
    AggregationType.AVERAGE, AggregationType.MINIMUM, AggregationType.MAXIMUM, AggregationType.COUNT,
    AggregationType.COUNT_DISTINCT );
  private static final String STAYS_BY_REGION = "SELECT REGION, SUM(STAYS) FROM STAY ";

  private Connection db;
  private LogicalModel model;
  private Category category;

  @BeforeClass
  public static void kettle() throws Exception {
    KettleClientEnvironment.init();
  }

  @Before
  public void data() throws Exception {
    db = DriverManager.getConnection( "jdbc:hsqldb:mem:conditionaggregation", "sa", "" );
    try ( Statement s = db.createStatement() ) {
      s.execute( "DROP TABLE STAY IF EXISTS" );
      s.execute( "DROP TABLE CHARGE IF EXISTS" );
      s.execute( "CREATE TABLE STAY (ID INTEGER, REGION VARCHAR(10), AMOUNT INTEGER, STAYS INTEGER)" );
      s.execute( "CREATE TABLE CHARGE (STAY_ID INTEGER, FEE INTEGER)" );
      // West: few large ones, East: many small ones, South: the same amount again and again
      int[][] amounts = { { 10, 9000, 20 }, { 100, 200, 300, 400, 500, 600 }, { 700, 700, 700, 700 } };
      String[] regions = { "West", "East", "South" };
      int id = 0;
      for ( int r = 0; r < regions.length; r++ ) {
        for ( int amount : amounts[r] ) {
          id++;
          s.execute( "INSERT INTO STAY VALUES (" + id + ", '" + regions[r] + "', " + amount + ", 1)" );
          // two charges for every other stay, so a join gives its row twice
          for ( int c = 0; c <= id % 2; c++ ) {
            s.execute( "INSERT INTO CHARGE VALUES (" + id + ", " + ( 10 * id + c ) + ")" );
          }
        }
      }
    }
    model = new LogicalModel();
    model.setId( "M" );
    model.setPhysicalModel( new SqlPhysicalModel() );
    category = new Category( model );
    category.setId( "C" );
    model.addCategory( category );
    LogicalTable stay = table( "STAY" );
    LogicalTable charge = table( "CHARGE" );
    LogicalColumn id = column( stay, "ID", DataType.NUMERIC, AggregationType.NONE );
    column( stay, "REGION", DataType.STRING, AggregationType.NONE );
    column( stay, "AMOUNT", DataType.NUMERIC, AggregationType.SUM );
    column( stay, "STAYS", DataType.NUMERIC, AggregationType.SUM );
    LogicalColumn stayId = column( charge, "STAY_ID", DataType.NUMERIC, AggregationType.NONE );
    column( charge, "FEE", DataType.NUMERIC, AggregationType.SUM );
    LogicalRelationship join = new LogicalRelationship( model, stay, charge, id, stayId );
    join.setRelationshipType( RelationshipType._1_N );
    model.addLogicalRelationship( join );
  }

  @After
  public void close() throws Exception {
    db.close();
  }

  private LogicalTable table( String name ) {
    SqlPhysicalTable physical = new SqlPhysicalTable( (SqlPhysicalModel) model.getPhysicalModel() );
    physical.setId( "P_" + name );
    physical.setTargetTable( name );
    physical.setTargetTableType( TargetTableType.TABLE );
    LogicalTable table = new LogicalTable( model, physical );
    table.setId( name );
    model.addLogicalTable( table );
    return table;
  }

  private LogicalColumn column( LogicalTable table, String name, DataType type, AggregationType aggregation ) {
    return column( table, name, name, TargetColumnType.COLUMN_NAME, type, aggregation );
  }

  private LogicalColumn column( LogicalTable table, String id, String target, TargetColumnType kind, DataType type,
      AggregationType aggregation ) {
    SqlPhysicalColumn physical = new SqlPhysicalColumn( (SqlPhysicalTable) table.getPhysicalTable() );
    physical.setId( "P_" + id );
    physical.setTargetColumn( target );
    physical.setTargetColumnType( kind );
    physical.setDataType( type );
    LogicalColumn column = new LogicalColumn();
    column.setId( id );
    column.setPhysicalColumn( physical );
    column.setLogicalTable( table );
    column.setAggregationType( aggregation );
    table.addLogicalColumn( column );
    category.addLogicalColumn( column );
    return column;
  }

  private Selection selection( String column, AggregationType aggregation ) {
    return new Selection( category, category.findLogicalColumn( column ), aggregation );
  }

  private List<Selection> staysByRegion() {
    return Arrays.asList( selection( "REGION", AggregationType.NONE ), selection( "STAYS", AggregationType.SUM ) );
  }

  private static Constraint and( String formula ) {
    return new Constraint( CombinationType.AND, formula );
  }

  private static Constraint or( String formula ) {
    return new Constraint( CombinationType.OR, formula );
  }

  private String sql( List<Selection> selections, Constraint security, Constraint... conditions ) throws Exception {
    return new SqlGenerator().getSQL( model, selections, Arrays.asList( conditions ), new ArrayList<Order>(),
      new DatabaseMeta( "db", "HYPERSONIC", "Native", "", "", "", "", "" ), "en_US", null, false, true, -1, security )
      .getQuery();
  }

  private List<String> rows( String sql ) throws Exception {
    List<String> rows = new ArrayList<String>();
    try ( Statement s = db.createStatement(); ResultSet r = s.executeQuery( sql ) ) {
      while ( r.next() ) {
        StringBuilder row = new StringBuilder();
        for ( int i = 1; i <= r.getMetaData().getColumnCount(); i++ ) {
          row.append( r.getString( i ) ).append( '|' );
        }
        rows.add( row.toString() );
      }
    }
    Collections.sort( rows );
    return rows;
  }

  private void assertSame( String expectedSql, List<Selection> selections, Constraint... conditions ) throws Exception {
    String sql = sql( selections, null, conditions );
    assertEquals( sql, rows( expectedSql ), rows( sql ) );
  }

  private void assertRefused( String why, Constraint... conditions ) throws Exception {
    try {
      fail( sql( staysByRegion(), null, conditions ) );
    } catch ( PentahoMetadataException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( why ) );
    }
  }

  private static String function( AggregationType type ) {
    switch ( type ) {
      case NONE:
        return "AMOUNT";
      case AVERAGE:
        return "AVG(AMOUNT)";
      case MINIMUM:
        return "MIN(AMOUNT)";
      case MAXIMUM:
        return "MAX(AMOUNT)";
      case COUNT_DISTINCT:
        return "COUNT(DISTINCT AMOUNT)";
      default:
        return type + "(AMOUNT)";
    }
  }

  @Test
  public void everyAggregationGivesWhatSqlGives() throws Exception {
    int[] limits = { 500, 2500, 600, 50, 600, 3, 3 };
    for ( AggregationType own : new AggregationType[] { AggregationType.SUM, AggregationType.AVERAGE, AggregationType.NONE, null } ) {
      for ( List<AggregationType> listed : Arrays.asList( null, ALL, Arrays.asList( AggregationType.SUM ) ) ) {
        category.findLogicalColumn( "AMOUNT" ).setAggregationType( own );
        category.findLogicalColumn( "AMOUNT" ).setAggregationList( listed );
        for ( AggregationType named : ALL ) {
          for ( String op : new String[] { " > ", " < " } ) {
            String compare = op + limits[ALL.indexOf( named )];
            boolean rows = named == AggregationType.NONE;
            String filter = ( rows ? " WHERE " : " HAVING " ) + function( named ) + compare;
            Constraint condition = and( "[C.AMOUNT." + named + "]" + compare );
            assertSame( rows ? STAYS_BY_REGION + filter + " GROUP BY REGION" : STAYS_BY_REGION + " GROUP BY REGION" + filter,
              staysByRegion(), condition );
            assertSame( "SELECT SUM(STAYS) FROM STAY" + filter, Arrays.asList( selection( "STAYS", AggregationType.SUM ) ), condition );
          }
        }
      }
    }
  }

  /** Nothing aggregated is selected: the condition alone makes the query group. */
  @Test
  public void onAColumnThatIsntSelected() throws Exception {
    assertSame( "SELECT REGION FROM STAY GROUP BY REGION HAVING AVG(AMOUNT) > 600",
      Arrays.asList( selection( "REGION", AggregationType.NONE ) ), and( "[C.AMOUNT.AVERAGE] > 600" ) );
    assertSame( "SELECT REGION FROM STAY WHERE AMOUNT > 500",
      Arrays.asList( selection( "REGION", AggregationType.NONE ) ), and( "[C.AMOUNT.NONE] > 500" ) );
  }

  @Test
  public void noAggregationNamedIsTheColumnsOwn() throws Exception {
    assertSame( STAYS_BY_REGION + "GROUP BY REGION HAVING SUM(AMOUNT) > 2500", staysByRegion(), and( "[C.AMOUNT] > 2500" ) );
    assertEquals( "SELECT STAY.REGION AS COL0 ,SUM(STAY.STAYS) AS COL1 FROM STAY STAY GROUP BY STAY.REGION HAVING ( SUM(STAY.AMOUNT) > 2500 )",
      sql( staysByRegion(), null, and( "[C.AMOUNT] > 2500" ) ).replaceAll( "\"", "" ).replaceAll( "\\s+", " " ).trim() );
  }

  /** Joined as they are today, where no aggregation is named: the SQL of such queries doesn't change. */
  @Test
  public void unnamedRowsOrAggregateAreLeftAlone() throws Exception {
    assertSame( STAYS_BY_REGION + "WHERE REGION = 'West' GROUP BY REGION HAVING SUM(AMOUNT) > 2500", staysByRegion(),
      and( "[C.REGION] = \"West\"" ), or( "[C.AMOUNT] > 2500" ) );
  }

  /** The rule applies as before, also beside a condition that names an aggregation. */
  @Test
  public void rowLevelSecurityKeepsItsSql() throws Exception {
    Constraint own = and( "[C.AMOUNT] > 2500" );
    String alone = sql( staysByRegion(), own ).replaceAll( "\"", "" ).replaceAll( "\\s+", " " ).trim();
    assertEquals( "SELECT STAY.REGION AS COL0 ,SUM(STAY.STAYS) AS COL1 FROM STAY STAY GROUP BY STAY.REGION HAVING ( SUM(STAY.AMOUNT) > 2500 )",
      alone );
    // an aggregation the column doesn't list is still its own there
    assertEquals( sql( staysByRegion(), own ), sql( staysByRegion(), and( "[C.AMOUNT.AVERAGE] > 2500" ) ) );
    Constraint region = and( "[C.REGION] = \"East\"" );
    assertEquals( rows( STAYS_BY_REGION + "WHERE REGION = 'East' AND AMOUNT > 300 GROUP BY REGION" ),
      rows( sql( staysByRegion(), region, and( "[C.AMOUNT.NONE] > 300" ) ) ) );
    assertEquals( rows( STAYS_BY_REGION + "WHERE AMOUNT > 300 GROUP BY REGION HAVING SUM(AMOUNT) > 2500" ),
      rows( sql( staysByRegion(), own, and( "[C.AMOUNT.NONE] > 300" ) ) ) );
  }

  /** The rows first, then the total of what is left. */
  @Test
  public void rowsAndAggregateTogether() throws Exception {
    String expected = STAYS_BY_REGION + "WHERE AMOUNT > 100 GROUP BY REGION HAVING COUNT(AMOUNT) > 3";
    assertEquals( Arrays.asList( "East|5|", "South|4|" ), rows( expected ) );
    assertSame( expected, staysByRegion(), and( "[C.AMOUNT.NONE] > 100" ), and( "[C.AMOUNT.COUNT] > 3" ) );
    assertSame( expected, staysByRegion(), and( "[C.AMOUNT.COUNT] > 3" ), and( "[C.AMOUNT.NONE] > 100" ) );
    // OR between conditions of one kind
    assertSame( STAYS_BY_REGION + "WHERE AMOUNT > 5000 OR AMOUNT < 15 GROUP BY REGION", staysByRegion(),
      and( "[C.AMOUNT.NONE] > 5000" ), or( "[C.AMOUNT.NONE] < 15" ) );
    assertSame( STAYS_BY_REGION + "GROUP BY REGION HAVING MIN(AMOUNT) < 15 OR MAX(AMOUNT) = 700", staysByRegion(),
      and( "[C.AMOUNT.MINIMUM] < 15" ), or( "[C.AMOUNT.MAXIMUM] = 700" ) );
    assertSame( STAYS_BY_REGION + "WHERE AMOUNT > 5000 OR AMOUNT < 500 GROUP BY REGION HAVING COUNT(AMOUNT) > 2", staysByRegion(),
      and( "[C.AMOUNT.NONE] > 5000" ), or( "[C.AMOUNT.NONE] < 500" ), and( "[C.AMOUNT.COUNT] > 2" ) );
    // in one condition, with a column the result is grouped by
    assertSame( STAYS_BY_REGION + "GROUP BY REGION HAVING REGION = 'West' OR COUNT(AMOUNT) > 5", staysByRegion(),
      and( "OR([C.REGION] = \"West\";[C.AMOUNT.COUNT] > 5)" ) );
  }

  @Test
  public void whatSqlCantDoIsRefused() throws Exception {
    assertRefused( "OR", and( "[C.AMOUNT.NONE] > 5000" ), or( "[C.AMOUNT.COUNT] > 3" ) );
    assertRefused( "OR", and( "[C.AMOUNT.COUNT] > 3" ), or( "[C.AMOUNT.NONE] > 5000" ) );
    assertRefused( "OR", and( "[C.AMOUNT.COUNT] > 3" ), new Constraint( CombinationType.OR_NOT, "[C.REGION] = \"West\"" ) );
    assertRefused( "one condition for each", and( "OR([C.AMOUNT.NONE] > 5000;[C.AMOUNT.COUNT] > 3)" ) );
    assertRefused( "one condition for each", and( "AND([C.ID] > 2;[C.AMOUNT.COUNT] > 3)" ) );
  }

  /** SUM(A) / SUM(B) has no value for each row, and no average. */
  @Test
  public void calculationsThatAggregate() throws Exception {
    LogicalTable stay = model.findLogicalTable( "STAY" );
    column( stay, "PER_STAY", "SUM([AMOUNT]) / SUM([STAYS])", TargetColumnType.OPEN_FORMULA, DataType.NUMERIC, AggregationType.SUM );
    column( stay, "DOUBLE_AMOUNT", "[AMOUNT] * 2", TargetColumnType.OPEN_FORMULA, DataType.NUMERIC, AggregationType.SUM );
    assertRefused( "aggregates already", and( "[C.PER_STAY.NONE] > 600" ) );
    assertRefused( "aggregates already", and( "[C.PER_STAY.AVERAGE] > 600" ) );
    assertSame( STAYS_BY_REGION + "GROUP BY REGION HAVING AVG(AMOUNT * 2) > 1300", staysByRegion(), and( "[C.DOUBLE_AMOUNT.AVERAGE] > 1300" ) );
    assertSame( STAYS_BY_REGION + "WHERE AMOUNT * 2 > 1000 GROUP BY REGION", staysByRegion(), and( "[C.DOUBLE_AMOUNT.NONE] > 1000" ) );
  }

  /** A stay with two charges is there twice, as in the same SQL join: a condition doesn't change that. */
  @Test
  public void acrossAJoin() throws Exception {
    String from = "SELECT REGION, SUM(STAYS) FROM STAY JOIN CHARGE ON STAY.ID = CHARGE.STAY_ID ";
    List<String> all = rows( from + "GROUP BY REGION" );
    assertFalse( "the join repeats stays", all.equals( rows( STAYS_BY_REGION + "GROUP BY REGION" ) ) );
    assertSame( from + "WHERE FEE > 50 GROUP BY REGION", staysByRegion(), and( "[C.FEE.NONE] > 50" ) );
    assertSame( from + "GROUP BY REGION HAVING AVG(FEE) > 50", staysByRegion(), and( "[C.FEE.AVERAGE] > 50" ) );
    assertSame( from + "WHERE FEE > 20 GROUP BY REGION HAVING COUNT(AMOUNT) > 5", staysByRegion(),
      and( "[C.FEE.NONE] > 20" ), and( "[C.AMOUNT.COUNT] > 5" ) );
    assertSame( from + "GROUP BY REGION HAVING COUNT(DISTINCT AMOUNT) > 2 AND MAX(FEE) > 60", staysByRegion(),
      and( "[C.AMOUNT.COUNT_DISTINCT] > 2" ), and( "[C.FEE.MAXIMUM] > 60" ) );
  }
}
