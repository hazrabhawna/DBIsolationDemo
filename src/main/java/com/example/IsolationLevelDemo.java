package com.example;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;

public class IsolationLevelDemo {

    private static final String DB_URL = "jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1";
    private static final String USER = "sa";
    private static final String PASS = "";

    public static void main(String[] args) {
        try {
            Class.forName("org.h2.Driver");
            initDB();

            System.out.println("\n--- Starting Isolation Level Demos ---\n");

            // H2 supports READ_UNCOMMITTED, READ_COMMITTED, REPEATABLE_READ, SERIALIZABLE
            // Note: In H2, Dirty Reads are only possible if MVCC is disabled or with
            // specific settings,
            // but we will try to set the isolation level and see the behavior.

            demonstrateDirtyRead();
            resetDB();

            demonstrateNonRepeatableRead();
            resetDB();

            demonstratePhantomRead();

            System.out.println("\n--- Demo Completed ---");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void initDB() throws SQLException {
        try (Connection conn = getConnection()) {
            Statement stmt = conn.createStatement();
            stmt.execute("CREATE TABLE IF NOT EXISTS accounts (id INT PRIMARY KEY, balance DECIMAL(10,2))");
            stmt.execute("DELETE FROM accounts");
            stmt.execute("INSERT INTO accounts (id, balance) VALUES (1, 1000.00)");
            stmt.execute("INSERT INTO accounts (id, balance) VALUES (2, 2000.00)");
        }
        System.out.println("Database initialized with Accounts: {1: 1000.00, 2: 2000.00}");
    }

    private static void resetDB() throws SQLException {
        try (Connection conn = getConnection()) {
            Statement stmt = conn.createStatement();
            stmt.execute("UPDATE accounts SET balance = 1000.00 WHERE id = 1");
        }
        System.out.println("Database reset (Account 1 balance = 1000.00).");
    }

    private static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(DB_URL, USER, PASS);
    }

    // Scenario 1: Dirty Read (Reading uncommitted data)
    // Transaction A updates a row but doesn't commit.
    // Transaction B reads the uncommitted row.
    // If A rolls back, B has read invalid data.
    private static void demonstrateDirtyRead() throws InterruptedException {
        System.out.println("\n=== Demonstration: Dirty Read (READ_UNCOMMITTED) ===");

        CountDownLatch latch1 = new CountDownLatch(1);
        CountDownLatch latch2 = new CountDownLatch(1);

        Thread t1 = new Thread(() -> {
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(false);
                conn.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED);

                System.out.println("T1: Updating balance to 5000...");
                try (PreparedStatement pstmt = conn
                        .prepareStatement("UPDATE accounts SET balance = 5000.00 WHERE id = 1")) {
                    pstmt.executeUpdate();
                }

                latch1.countDown(); // Let T2 read
                latch2.await(); // Wait for T2 to read

                System.out.println("T1: Rolling back...");
                conn.rollback();

            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        Thread t2 = new Thread(() -> {
            try {
                latch1.await(); // Wait for T1 to update
                try (Connection conn = getConnection()) {
                    conn.setAutoCommit(false);
                    conn.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED);

                    System.out.printf("T2 (READ_UNCOMMITTED): Reading balance... ");
                    try (Statement stmt = conn.createStatement();
                            ResultSet rs = stmt.executeQuery("SELECT balance FROM accounts WHERE id = 1")) {
                        if (rs.next()) {
                            System.out.println("Balance = " + rs.getBigDecimal("balance"));
                        }
                    }
                }
                latch2.countDown(); // Let T1 rollback
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        t1.start();
        t2.start();
        t1.join();
        t2.join();

        // Check final state
        try (Connection conn = getConnection()) {
            try (Statement stmt = conn.createStatement();
                    ResultSet rs = stmt.executeQuery("SELECT balance FROM accounts WHERE id = 1")) {
                if (rs.next()) {
                    System.out.println("Final Balance after rollback = " + rs.getBigDecimal("balance"));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    // Scenario 2: Non-Repeatable Read (Reading different values in same
    // transaction)
    // Transaction A reads a row.
    // Transaction B updates the row and commits.
    // Transaction A reads the row again and sees new value.
    private static void demonstrateNonRepeatableRead() throws InterruptedException {
        System.out.println("\n=== Demonstration: Non-Repeatable Read (READ_COMMITTED) ===");

        CountDownLatch latch1 = new CountDownLatch(1);
        CountDownLatch latch2 = new CountDownLatch(1);

        Thread t1 = new Thread(() -> {
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(false);
                conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);

                System.out.print("T1: 1st Read balance... ");
                try (Statement stmt = conn.createStatement();
                        ResultSet rs = stmt.executeQuery("SELECT balance FROM accounts WHERE id = 1")) {
                    if (rs.next()) {
                        System.out.println("Balance = " + rs.getBigDecimal("balance"));
                    }
                }

                latch1.countDown(); // Let T2 update
                latch2.await(); // Wait for T2 to commit

                System.out.print("T1: 2nd Read balance... ");
                try (Statement stmt = conn.createStatement();
                        ResultSet rs = stmt.executeQuery("SELECT balance FROM accounts WHERE id = 1")) {
                    if (rs.next()) {
                        System.out.println("Balance = " + rs.getBigDecimal("balance") + " (Different value!)");
                    }
                }
                conn.commit();

            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        Thread t2 = new Thread(() -> {
            try {
                latch1.await(); // Wait for T1 to read first time
                try (Connection conn = getConnection()) {
                    conn.setAutoCommit(false);
                    // Isolation level doesn't matter much for the update transaction here, default
                    // is fine

                    System.out.println("T2: Updating balance to 8888 and committing...");
                    try (PreparedStatement pstmt = conn
                            .prepareStatement("UPDATE accounts SET balance = 8888.00 WHERE id = 1")) {
                        pstmt.executeUpdate();
                    }
                    conn.commit();
                }
                latch2.countDown(); // Let T1 read again
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        t1.start();
        t2.start();
        t1.join();
        t2.join();
    }

    // Scenario 3: Phantom Read
    // Transaction A reads a set of rows matching a condition.
    // Transaction B inserts/deletes a row matching that condition and commits.
    // Transaction A reads again and sees different set of rows.
    private static void demonstratePhantomRead() throws InterruptedException {
        System.out.println("\n=== Demonstration: Phantom Read (READ_COMMITTED vs REPEATABLE_READ) ===");
        // Note: REPEATABLE_READ in some DBs prevents Non-Repeatable reads but allows
        // Phantoms.
        // H2's REPEATABLE_READ might behave like SERIALIZABLE regarding phantoms
        // depending on MVCC.
        // Let's test with READ_COMMITTED first which definitely allows it.

        CountDownLatch latch1 = new CountDownLatch(1);
        CountDownLatch latch2 = new CountDownLatch(1);

        Thread t1 = new Thread(() -> {
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(false);
                conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);

                System.out.print("T1: Counting accounts > 500... ");
                try (Statement stmt = conn.createStatement();
                        ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM accounts WHERE balance > 500")) {
                    if (rs.next()) {
                        System.out.println("Count = " + rs.getInt(1));
                    }
                }

                latch1.countDown(); // Let T2 insert
                latch2.await(); // Wait for T2 to commit

                System.out.print("T1: Counting accounts > 500 again... ");
                try (Statement stmt = conn.createStatement();
                        ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM accounts WHERE balance > 500")) {
                    if (rs.next()) {
                        System.out.println("Count = " + rs.getInt(1) + " (Phantom row appeared!)");
                    }
                }
                conn.commit();

            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        Thread t2 = new Thread(() -> {
            try {
                latch1.await();
                try (Connection conn = getConnection()) {
                    conn.setAutoCommit(false);

                    System.out.println("T2: Inserting new account with balance 3000 and committing...");
                    try (PreparedStatement pstmt = conn
                            .prepareStatement("INSERT INTO accounts (id, balance) VALUES (99, 3000.00)")) {
                        pstmt.executeUpdate();
                    }
                    conn.commit();
                }
                latch2.countDown();
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        t1.start();
        t2.start();
        t1.join();
        t2.join();
    }
}
