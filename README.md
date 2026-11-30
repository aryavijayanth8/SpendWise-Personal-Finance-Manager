# SpendWise — Your money. Your clarity.

SpendWise is a Java-based personal finance manager built as a collaborative academic project. It helps users record income and expenses, organize transactions by category, set monthly budgets, and review their cash flow through reports and spending insights.

The project includes a Java Swing desktop application and a lightweight local web dashboard backed by MySQL.

## Project highlights

- **Income and expense tracking** with transaction dates, categories, descriptions, and INR amounts.
- **Category management** for income and expense types.
- **Monthly budgeting** with overall and category-specific limits and budget progress indicators.
- **Financial dashboard and reports** for income, expenses, savings, category breakdowns, and month-wise comparisons.
- **Spending insights** including rule-based unusual-spending detection, expense forecasting, and a what-if simulator.
- **CSV export** for working with financial records outside the application.
- **Desktop interface** built with Java Swing, FlatLaf, and JFreeChart.
- **Local web dashboard** for viewing monthly totals, reviewing transactions, and adding a transaction from a browser.
- **Database integrity** enforced with MySQL constraints, foreign keys, and parameterized JDBC queries.

## Technology stack

| Area | Technology |
| --- | --- |
| Language | Java 21 |
| Desktop UI | Java Swing, FlatLaf |
| Charts | JFreeChart |
| Database | MySQL 8, InnoDB |
| Database connectivity | JDBC, MySQL Connector/J |
| Build | Maven |
| Testing | JUnit 5 |
| Web dashboard | Java built-in `HttpServer`, HTML, CSS, JavaScript |

## Architecture

The codebase follows a layered structure so that the user interface, business rules, and persistence logic remain separated.

```text
Swing UI / Local Web Dashboard
              |
              v
        Service Layer
  validation, budgets, analytics
              |
              v
       Repository Layer
       JDBC / SQL queries
              |
              v
          MySQL 8
```

- **Presentation:** `com.spendwise.ui` contains the Swing screens, reusable components, theme, and charts. `com.spendwise.server` contains the local web dashboard and its HTTP endpoints.
- **Service:** `com.spendwise.service` contains transaction, category, budget, reporting, and spending-analysis logic.
- **Data access:** `com.spendwise.repository` contains repository interfaces and JDBC implementations. `com.spendwise.database` manages database connections.
- **Domain model:** `com.spendwise.model` contains the entities and result types used throughout the application.

## Database design

The SQL scripts are in `database/`:

- `schema.sql` creates the tables, constraints, and indexes.
- `sample_data.sql` inserts sample records for a local demonstration.

Some notable database decisions:

- Transactions use a composite foreign key to ensure that a transaction's type matches its category type.
- Category deletion is restricted when historical transactions depend on that category.
- A generated `category_key` supports a unique constraint for both overall monthly budgets and category-specific budgets.
- Amounts are stored as `DECIMAL`, and JDBC statements use parameters rather than concatenating user input into SQL.

## Getting started

### Prerequisites

- JDK 21
- Apache Maven 3.8 or later
- MySQL 8.x

Confirm Java and Maven are available:

```bash
java -version
mvn -version
```

### 1. Create the database

Start MySQL and create the database:

```sql
CREATE DATABASE spendwise;
```

From the project root, import the schema and optional sample data (adjust the MySQL username if needed):

```bash
mysql -u root -p spendwise < database/schema.sql
mysql -u root -p spendwise < database/sample_data.sql
```

### 2. Configure the database connection

Copy `src/main/resources/application.properties.example` to `src/main/resources/application.properties` and update the credentials for your local MySQL installation:

```properties
db.url=jdbc:mysql://localhost:3306/spendwise?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
db.user=YOUR_MYSQL_USER
db.password=YOUR_MYSQL_PASSWORD
```

The real `application.properties` file is intentionally excluded from version control. Never commit personal database credentials.

### 3. Build and test

```bash
mvn clean test
```

### 4. Run the desktop application

```bash
mvn exec:java
```

### 5. Run the web dashboard only

```bash
mvn exec:java -Dexec.args="--web"
```

Then open `http://127.0.0.1:8080` in a browser. The web server is intended for local demonstration and binds to the loopback interface. Do not expose it to a public network: the demo interface does not provide user authentication.

## Repository structure

```text
Spend_Wise/
├── database/
│   ├── schema.sql
│   └── sample_data.sql
├── src/
│   ├── main/java/com/spendwise/
│   │   ├── database/
│   │   ├── model/
│   │   ├── repository/
│   │   ├── server/
│   │   ├── service/
│   │   ├── ui/
│   │   └── util/
│   ├── main/resources/
│   │   └── application.properties.example
│   └── test/java/com/spendwise/
├── DEMO_SCRIPT.md
├── VIVA_GUIDE.md
├── pom.xml
└── README.md
```

## Academic presentation resources

- [`DEMO_SCRIPT.md`](DEMO_SCRIPT.md) — an 8-minute walkthrough and demonstration plan.
- [`VIVA_GUIDE.md`](VIVA_GUIDE.md) — technical viva questions, architecture notes, and Java/DBMS concept mapping.

## Collaboration and attribution

SpendWise was developed collaboratively as an academic project. This portfolio repository is based on the team's original project repository, and the Git history is retained to preserve the original development record and contributor attribution. It should be understood as a team project, not represented as an entirely solo implementation.

Original project repository: [AryaA2007/Spend_Wise](https://github.com/AryaA2007/Spend_Wise).

## Scope and responsible use

SpendWise is an educational project, not a banking platform or a source of professional financial advice. Use fictional sample data for demonstrations. Keep real financial data private, secure your local database, and do not expose the unauthenticated local web dashboard to the internet.
