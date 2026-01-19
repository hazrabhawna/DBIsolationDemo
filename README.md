# DB Isolation Level Demo

This is a mini Java project to demonstrate Database Isolation Levels using H2 Database.

## Prerequisites
- Java 21
- Maven

## How to Run
1. Build the project:
   ```sh
   mvn clean package dependency:copy-dependencies
   ```

2. Run the demo:
   ```sh
   java -cp "target/db-isolation-demo-1.0-SNAPSHOT.jar;target/dependency/*" com.example.IsolationLevelDemo
   ```

## Scenarios Covered

1.  **Dirty Read (READ_UNCOMMITTED)**
    - Effect: Transaction B reads uncommitted data from Transaction A.
    - Result: Transaction A rolls back, so Transaction B worked with invalid data.

2.  **Non-Repeatable Read (READ_COMMITTED)**
    - Effect: Transaction A reads a row twice. In between, Transaction B updates and commits that row.
    - Result: Transaction A gets different values for the same query within the same transaction.

3.  **Phantom Read (READ_COMMITTED)**
    - Effect: Transaction A queries a set of rows. Transaction B inserts a new row that matches the query.
    - Result: Transaction A sees a "phantom" row appearing in the second read.
