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
import java.util.*;
import org.junit.Test;
import org.junit.Assert;
import org.pentaho.metadata.model.SqlPhysicalTable;
import org.pentaho.pms.mql.dialect.SQLQueryModel;
import org.pentaho.metadata.model.concept.types.TargetTableType;
import org.pentaho.di.core.database.DatabaseMeta;

import org.pentaho.metadata.model.LogicalModel;

import org.pentaho.metadata.model.LogicalTable;
import org.pentaho.metadata.model.LogicalColumn;
import org.pentaho.metadata.model.LogicalRelationship;
import org.pentaho.metadata.model.SqlPhysicalColumn;
import org.pentaho.metadata.model.concept.types.RelationshipType;
import org.pentaho.pms.mql.dialect.SQLJoin;

import org.pentaho.metadata.query.model.Constraint;
import org.mockito.Mockito;

public class SqlGeneratorTest {
  @Test
  public void testGenerateFromAndWhere() throws Exception {
    String TABLE_NAME = "TABLE1";
    String INLINE_SQL = "select idt1 as f1,field2 as f2,field3 as f3,field4 as f4,field5 as f5,field6 as f6,field7 as f7,idt1,field2,field3,field4,field5,field6,field7 from test.t1";
    SqlGenerator sqlg = new SqlGenerator();
    SQLQueryModel query = new SQLQueryModel();
    List<LogicalTable> userBusinessTales = new ArrayList<LogicalTable>();

    LogicalTable logicalTable = new LogicalTable();
    SqlPhysicalTable physicalTable = new SqlPhysicalTable();
    physicalTable.setTargetTable( TABLE_NAME );
    physicalTable.setTargetTableType( TargetTableType.INLINE_SQL );
    logicalTable.setPhysicalTable( physicalTable );
    userBusinessTales.add( logicalTable );

    logicalTable = new LogicalTable();
    physicalTable = new SqlPhysicalTable();
    physicalTable.setTargetTable( TABLE_NAME );
    physicalTable.setTargetTableType( TargetTableType.TABLE );
    logicalTable.setPhysicalTable( physicalTable );
    userBusinessTales.add( logicalTable );

    logicalTable = new LogicalTable();
    physicalTable = new SqlPhysicalTable();
    physicalTable.setTargetTable( INLINE_SQL );
    physicalTable.setTargetTableType( TargetTableType.TABLE );
    logicalTable.setPhysicalTable( physicalTable );
    userBusinessTales.add( logicalTable );

    LogicalModel model = new LogicalModel();
    Path path = null;
    List<Constraint> conditions = null;//new ArrayList<Constraint>();
    Map<LogicalTable, String> tableAliases = new HashMap<LogicalTable, String>();
    Map<Constraint, SqlOpenFormula> constraintFormulaMap = new HashMap<Constraint, SqlOpenFormula>();
    Map<String, Object> parameters = new HashMap<String, Object>();
    boolean genAsPreparedStatement = false;
    DatabaseMeta databaseMeta = Mockito.mock(DatabaseMeta.class);
    String schemaName = null;
    Mockito.doReturn( TABLE_NAME ).when(databaseMeta).getQuotedSchemaTableCombination( Mockito.any(), Mockito.anyString() );
    String locale  = "en_US";
    sqlg.generateFromAndWhere( query, userBusinessTales, model, path, conditions,  tableAliases,
       constraintFormulaMap, parameters, genAsPreparedStatement,  databaseMeta,  locale );
    Assert.assertEquals("(" + TABLE_NAME + ")",query.getTables().get(0).getTableName() );
    Assert.assertEquals(TABLE_NAME ,query.getTables().get(1).getTableName() );
    Assert.assertEquals("(" + INLINE_SQL + ")",query.getTables().get(2).getTableName() );
  }

  /** CWBA-509: an outer join names a SQL query table as the table list does, in brackets, on either side. */
  @Test
  public void testOuterJoinWithSqlQueryTable() throws Exception {
    String sql = "SELECT ACCOUNT_ID, COUNT(*) AS TICKETS FROM SUPPORT_TICKET GROUP BY ACCOUNT_ID";
    DatabaseMeta databaseMeta = Mockito.mock( DatabaseMeta.class );
    Mockito.doAnswer( a -> "\"" + a.getArgument( 0 ) + "\"" ).when( databaseMeta ).quoteField( Mockito.anyString() );
    Mockito.doAnswer( a -> "\"" + a.getArgument( 0 ) + "\".\"" + a.getArgument( 1 ) + "\"" ).when( databaseMeta )
      .getQuotedSchemaTableCombination( Mockito.any(), Mockito.anyString() );
    for ( RelationshipType type : new RelationshipType[] { RelationshipType._0_N, RelationshipType._N_0, RelationshipType._0_0, RelationshipType._1_N } ) {
      for ( boolean queryFirst : new boolean[] { false, true } ) {
        LogicalTable accounts = table( "ACCOUNT", TargetTableType.TABLE, "ACCOUNT_ID" );
        LogicalTable tickets = table( sql, TargetTableType.INLINE_SQL, "ACCOUNT_ID" );
        LogicalTable from = queryFirst ? tickets : accounts;
        LogicalTable to = queryFirst ? accounts : tickets;
        LogicalRelationship relation = new LogicalRelationship();
        relation.setFromTable( from );
        relation.setToTable( to );
        relation.setFromColumn( from.getLogicalColumns().get( 0 ) );
        relation.setToColumn( to.getLogicalColumns().get( 0 ) );
        relation.setRelationshipType( type );
        Path path = new Path();
        path.addRelationship( relation );
        Map<LogicalTable, String> aliases = new HashMap<LogicalTable, String>();
        aliases.put( accounts, "BT_ACCOUNT" );
        aliases.put( tickets, "BT_TICKETS" );
        SQLQueryModel query = new SQLQueryModel();
        new SqlGenerator().generateFromAndWhere( query, Arrays.asList( accounts, tickets ), new LogicalModel(), path, null, aliases,
          new HashMap<Constraint, SqlOpenFormula>(), new HashMap<String, Object>(), false, databaseMeta, "en_US" );
        SQLJoin join = query.getJoins().get( 0 );
        String what = type + ( queryFirst ? ", query table first" : "" );
        Assert.assertEquals( what, queryFirst ? "(" + sql + ")" : "\"PUBLIC\".\"ACCOUNT\"", join.getLeftTablename() );
        Assert.assertEquals( what, queryFirst ? "\"PUBLIC\".\"ACCOUNT\"" : "(" + sql + ")", join.getRightTablename() );
        Assert.assertEquals( what, "(" + sql + ")", query.getTables().get( 1 ).getTableName() );
      }
    }
  }

  private static LogicalTable table( String target, TargetTableType type, String column ) {
    SqlPhysicalTable physicalTable = new SqlPhysicalTable();
    physicalTable.setTargetTable( target );
    physicalTable.setTargetTableType( type );
    if ( type == TargetTableType.TABLE ) {
      physicalTable.setTargetSchema( "PUBLIC" );
    }
    LogicalTable table = new LogicalTable();
    table.setPhysicalTable( physicalTable );
    SqlPhysicalColumn physicalColumn = new SqlPhysicalColumn( physicalTable );
    physicalColumn.setTargetColumn( column );
    LogicalColumn logicalColumn = new LogicalColumn();
    logicalColumn.setPhysicalColumn( physicalColumn );
    logicalColumn.setLogicalTable( table );
    table.addLogicalColumn( logicalColumn );
    return table;
  }
}
