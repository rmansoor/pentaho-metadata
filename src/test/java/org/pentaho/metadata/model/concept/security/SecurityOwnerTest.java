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


package org.pentaho.metadata.model.concept.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;
import org.pentaho.metadata.model.concept.security.SecurityOwner.OwnerType;
import org.pentaho.metadata.util.RowLevelSecurityHelper;

/**
 * Owners looked up by an equal, newly created key in the access list ({@link Security}) and in the row rules
 * ({@link RowLevelSecurity}) (CWBA-339).
 */
public class SecurityOwnerTest {

  private static final int READ = 1;
  private static final int ALL = 31;

  private static SecurityOwner role( String name ) {
    return new SecurityOwner( OwnerType.ROLE, name );
  }

  private static SecurityOwner user( String name ) {
    return new SecurityOwner( OwnerType.USER, name );
  }

  @Test
  public void equalOwnersHaveTheSameHashCode() {
    assertEquals( role( "Business Analyst" ), role( "Business Analyst" ) );
    assertEquals( role( "Business Analyst" ).hashCode(), role( "Business Analyst" ).hashCode() );
  }

  @Test
  public void equalsAndCompareToAgree() {
    SecurityOwner[] owners = { role( "admin" ), role( "Admin" ), role( "admin2" ), user( "admin" ), user( "Admin" ) };
    for ( int i = 0; i < owners.length; i++ ) {
      for ( int j = 0; j < owners.length; j++ ) {
        assertEquals( i == j, owners[i].equals( owners[j] ) );
        assertEquals( i == j, owners[i].compareTo( owners[j] ) == 0 );
      }
    }
  }

  @Test
  public void ownersWithoutATypeOrNameCanBeCompared() {
    assertEquals( new SecurityOwner(), new SecurityOwner() );
    assertEquals( new SecurityOwner().hashCode(), new SecurityOwner().hashCode() );
    assertNotEquals( new SecurityOwner(), role( "Admin" ) );
    assertNotEquals( role( "Admin" ), new SecurityOwner() );
    assertNotEquals( role( null ), user( null ) );
    assertNotEquals( role( "Admin" ), null );
  }

  @Test
  public void accessListFindsAnEqualOwner() {
    Security security = new Security();
    security.putOwnerRights( role( "Business Analyst" ), READ );

    assertEquals( READ, security.getOwnerRights( role( "Business Analyst" ) ) );
    assertTrue( security.getOwners().contains( role( "Business Analyst" ) ) );
    assertFalse( security.getOwners().contains( user( "Business Analyst" ) ) );
    assertFalse( security.getOwners().contains( role( "business analyst" ) ) );
  }

  @Test
  public void removingAnEqualOwnerTakesItsAccessAway() {
    Security security = new Security();
    security.putOwnerRights( role( "Business Analyst" ), READ );
    security.putOwnerRights( user( "suzy" ), READ );

    security.removeOwnerRights( role( "Business Analyst" ) );

    assertEquals( Collections.singletonMap( user( "suzy" ), READ ), security.getOwnerAclMap() );
  }

  @Test
  public void reducedRightsReplaceTheOldOnes() {
    Security security = new Security();
    security.putOwnerRights( user( "suzy" ), ALL );
    security.putOwnerRights( user( "suzy" ), READ );

    // access checks combine every entry that matches the user, so a second entry would keep the old rights
    assertEquals( 1, security.getOwnerAclMap().size() );
    assertEquals( READ, security.getOwnerRights( user( "suzy" ) ) );
  }

  @Test
  public void equalAccessListsAndRowRulesAreEqual() {
    Security one = new Security();
    one.putOwnerRights( user( "suzy" ), READ );
    Security other = new Security();
    other.putOwnerRights( user( "suzy" ), READ );
    assertEquals( one, other );

    assertEquals( rules( user( "suzy" ), "TRUE()" ), rules( user( "suzy" ), "TRUE()" ) );
    assertNotEquals( rules( user( "suzy" ), "TRUE()" ), rules( role( "suzy" ), "TRUE()" ) );
  }

  @Test
  public void rowRuleIsFoundForAnEqualOwner() {
    RowLevelSecurity rls = rules( role( "Sales" ), "[T.REGION] = \"EMEA\"" );

    assertEquals( "[T.REGION] = \"EMEA\"", rls.getRoleBasedConstraintMap().get( role( "Sales" ) ) );
    assertNull( rls.getRoleBasedConstraintMap().get( user( "Sales" ) ) );
    assertNull( rls.getRoleBasedConstraintMap().get( role( "sales" ) ) );
  }

  @Test
  public void narrowerRowRuleReplacesTheOldOne() {
    RowLevelSecurity rls = rules( role( "Sales" ), "TRUE()" );
    rls.getRoleBasedConstraintMap().put( role( "Sales" ), "[T.REGION] = \"EMEA\"" );

    // a second entry would give OR(TRUE();[T.REGION] = "EMEA"), which is every row
    assertEquals( "[T.REGION] = \"EMEA\"", constraint( rls, "Sales" ) );
  }

  @Test
  public void removedRowRuleGivesNoRows() {
    RowLevelSecurity rls = rules( role( "Sales" ), "TRUE()" );
    rls.getRoleBasedConstraintMap().remove( role( "Sales" ) );

    assertEquals( "FALSE()", constraint( rls, "Sales" ) );
  }

  @Test
  public void lookupsWorkAfterSerialization() throws Exception {
    Security security = new Security();
    security.putOwnerRights( role( "Business Analyst" ), READ );

    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try ( ObjectOutputStream out = new ObjectOutputStream( bytes ) ) {
      out.writeObject( security );
    }
    try ( ObjectInputStream in = new ObjectInputStream( new ByteArrayInputStream( bytes.toByteArray() ) ) ) {
      assertEquals( READ, ( (Security) in.readObject() ).getOwnerRights( role( "Business Analyst" ) ) );
    }
  }

  @Test
  public void hashAndTreeMapsHoldTheSameOwners() {
    Map<SecurityOwner, Integer> hash = new HashMap<>();
    for ( SecurityOwner owner : Arrays.asList( role( "a" ), role( "a" ), user( "a" ), role( "A" ) ) ) {
      hash.put( owner, READ );
    }
    assertEquals( 3, hash.size() );
    assertEquals( 3, new TreeMap<>( hash ).size() );
  }

  private static RowLevelSecurity rules( SecurityOwner owner, String formula ) {
    Map<SecurityOwner, String> rules = new HashMap<>();
    rules.put( owner, formula );
    return new RowLevelSecurity( rules );
  }

  private static String constraint( RowLevelSecurity rls, String role ) {
    return new RowLevelSecurityHelper().getOpenFormulaSecurityConstraint( rls, "suzy", Arrays.asList( role ) );
  }
}
