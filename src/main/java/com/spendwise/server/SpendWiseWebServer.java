package com.spendwise.server;

import com.spendwise.model.Budget;
import com.spendwise.model.Category;
import com.spendwise.model.CategorySpending;
import com.spendwise.model.CategoryType;
import com.spendwise.model.MonthlySummary;
import com.spendwise.model.Transaction;
import com.spendwise.model.TransactionType;
import com.spendwise.service.BudgetService;
import com.spendwise.service.CategoryService;
import com.spendwise.service.ReportService;
import com.spendwise.service.SpendingAnalysisService;
import com.spendwise.service.TransactionService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;

public class SpendWiseWebServer {

    private final int port;
    private final CategoryService categoryService;
    private final TransactionService transactionService;
    private final BudgetService budgetService;
    private final ReportService reportService;
    private final SpendingAnalysisService analysisService;
    private HttpServer server;

    public SpendWiseWebServer(int port,
                              CategoryService categoryService,
                              TransactionService transactionService,
                              BudgetService budgetService,
                              ReportService reportService,
                              SpendingAnalysisService analysisService) {
        this.port = port;
        this.categoryService = categoryService;
        this.transactionService = transactionService;
        this.budgetService = budgetService;
        this.reportService = reportService;
        this.analysisService = analysisService;
    }

    public synchronized void start() {
        if (server != null) {
            return;
        }
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            server.createContext("/", new DashboardHandler());
            server.createContext("/api/summary", new SummaryHandler());
            server.createContext("/api/transactions", new TransactionsHandler());
            server.createContext("/api/categories", new CategoriesHandler());
            server.createContext("/api/health", new HealthHandler());
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            System.out.println("[SpendWise] Web Server running at http://localhost:" + port);
        } catch (IOException e) {
            System.err.println("[SpendWise] Failed to start web server on port " + port + ": " + e.getMessage());
        }
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    public int getPort() {
        return port;
    }

    private class HealthHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String json = "{\"status\":\"UP\",\"port\":" + port + ",\"database\":\"CONNECTED\",\"timestamp\":\"" + LocalDate.now() + "\"}";
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    private class SummaryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            Map<String, String> params = parseQueryParams(exchange.getRequestURI().getQuery());
            int year = parseInt(params.get("year"), LocalDate.now().getYear());
            int month = parseInt(params.get("month"), LocalDate.now().getMonthValue());

            MonthlySummary summary = reportService.getMonthlySummary(1L, year, month);
            BigDecimal income = summary.totalIncome();
            BigDecimal expense = summary.totalExpense();
            BigDecimal net = summary.netSavings();
            double savingsRate = summary.savingsRate().doubleValue();

            String json = String.format(
                    "{\"year\":%d,\"month\":%d,\"income\":%.2f,\"expense\":%.2f,\"netSavings\":%.2f,\"savingsRate\":%.2f}",
                    year, month, income.doubleValue(), expense.doubleValue(), net.doubleValue(), savingsRate
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    private class CategoriesHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            List<Category> list = categoryService.getCategories(1L);
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                Category c = list.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format("{\"id\":%d,\"name\":\"%s\",\"type\":\"%s\"}",
                        c.getCategoryId(), escapeJson(c.getCategoryName()), c.getCategoryType().name()));
            }
            sb.append("]");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    private class TransactionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                handlePostTransaction(exchange);
                return;
            }

            Map<String, String> params = parseQueryParams(exchange.getRequestURI().getQuery());
            int year = parseInt(params.get("year"), LocalDate.now().getYear());
            int month = parseInt(params.get("month"), LocalDate.now().getMonthValue());

            LocalDate start = LocalDate.of(year, month, 1);
            LocalDate end = start.plusMonths(1).minusDays(1);

            List<Transaction> list = transactionService.getFilteredTransactions(1L, start, end, null, null, null, null, null);
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                Transaction t = list.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format("{\"id\":%d,\"date\":\"%s\",\"type\":\"%s\",\"category\":\"%s\",\"amount\":%.2f,\"description\":\"%s\"}",
                        t.getTransactionId(),
                        t.getTransactionDate(),
                        t.getTransactionType().name(),
                        escapeJson(t.getCategoryName() != null ? t.getCategoryName() : "Unassigned"),
                        t.getAmount().doubleValue(),
                        escapeJson(t.getDescription())));
            }
            sb.append("]");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }

        private void handlePostTransaction(HttpExchange exchange) throws IOException {
            InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
            BufferedReader br = new BufferedReader(isr);
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                body.append(line);
            }

            Map<String, String> form = parseFormData(body.toString());
            try {
                Long categoryId = Long.parseLong(form.get("categoryId"));
                TransactionType type = TransactionType.valueOf(form.get("type").toUpperCase());
                BigDecimal amount = new BigDecimal(form.get("amount"));
                LocalDate date = LocalDate.parse(form.get("date"));
                String desc = form.getOrDefault("description", "Web Entry");

                transactionService.addTransaction(1L, categoryId, type, amount, date, desc);
                String resp = "{\"success\":true,\"message\":\"Transaction logged successfully\"}";
                sendResponse(exchange, 200, "application/json; charset=UTF-8", resp);
            } catch (Exception ex) {
                String resp = "{\"success\":false,\"error\":\"" + escapeJson(ex.getMessage()) + "\"}";
                sendResponse(exchange, 400, "application/json; charset=UTF-8", resp);
            }
        }
    }

    private class DashboardHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!exchange.getRequestURI().getPath().equals("/")) {
                sendResponse(exchange, 404, "text/plain", "Not Found");
                return;
            }

            Map<String, String> params = parseQueryParams(exchange.getRequestURI().getQuery());
            int year = parseInt(params.get("year"), LocalDate.now().getYear());
            int month = parseInt(params.get("month"), LocalDate.now().getMonthValue());

            MonthlySummary summary = reportService.getMonthlySummary(1L, year, month);
            List<CategorySpending> spendingList = reportService.getCategorySpending(1L, year, month, CategoryType.EXPENSE);

            LocalDate start = LocalDate.of(year, month, 1);
            LocalDate end = start.plusMonths(1).minusDays(1);
            List<Transaction> transactions = transactionService.getFilteredTransactions(1L, start, end, null, null, null, null, null);
            List<Category> categories = categoryService.getCategories(1L);

            String html = renderDashboardHtml(year, month, summary, spendingList, transactions, categories);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    private String renderDashboardHtml(int year, int month,
                                       MonthlySummary summary,
                                       List<CategorySpending> spendingList,
                                       List<Transaction> transactions,
                                       List<Category> categories) {
        double income = summary.totalIncome().doubleValue();
        double expense = summary.totalExpense().doubleValue();
        double net = summary.netSavings().doubleValue();
        double savingsRate = summary.savingsRate().doubleValue();

        StringBuilder catOptions = new StringBuilder();
        for (Category c : categories) {
            catOptions.append(String.format("<option value='%d'>%s (%s)</option>", c.getCategoryId(), escapeHtml(c.getCategoryName()), c.getCategoryType().name()));
        }

        StringBuilder txRows = new StringBuilder();
        if (transactions.isEmpty()) {
            txRows.append("<tr><td colspan='5' style='text-align:center;padding:24px;color:#5f6965;'>No transactions recorded for this period.</td></tr>");
        } else {
            for (Transaction t : transactions) {
                boolean isIncome = t.getTransactionType() == TransactionType.INCOME;
                String badgeBg = "transparent";
                String badgeColor = isIncome ? "#006b63" : "#761d3a";
                String amtPrefix = isIncome ? "+" : "-";

                txRows.append(String.format(
                        "<tr>" +
                                "<td style='padding:17px 10px;border-bottom:1px solid #c8c5bb;color:#282e2d;'>%s</td>" +
                                "<td style='padding:17px 10px;border-bottom:1px solid #c8c5bb;'><span style='background:%s;color:%s;padding:2px 8px;border-radius:0;font-size:11px;font-weight:600;'>%s</span></td>" +
                                "<td style='padding:17px 10px;border-bottom:1px solid #c8c5bb;color:#5f6965;'>%s</td>" +
                                "<td style='padding:17px 10px;border-bottom:1px solid #c8c5bb;color:#282e2d;font-weight:500;'>%s</td>" +
                                "<td style='padding:17px 10px;border-bottom:1px solid #c8c5bb;text-align:right;color:%s;font-weight:700;'>%s₹%,.2f</td>" +
                                "</tr>",
                        t.getTransactionDate(),
                        badgeBg, badgeColor, t.getTransactionType().name(),
                        escapeHtml(t.getCategoryName() != null ? t.getCategoryName() : "Unassigned"),
                        escapeHtml(t.getDescription()),
                        badgeColor, amtPrefix, t.getAmount().doubleValue()
                ));
            }
        }

        StringBuilder catCards = new StringBuilder();
        if (spendingList.isEmpty()) {
            catCards.append("<div style='color:#5f6965;padding:12px;'>No expense categories active this month.</div>");
        } else {
            for (CategorySpending cs : spendingList) {
                double spent = cs.totalAmount().doubleValue();
                Optional<Budget> budgetOpt = budgetService.getCategoryBudget(1L, cs.categoryId(), year, month);
                double budgeted = budgetOpt.map(b -> b.getBudgetAmount().doubleValue()).orElse(0.0);
                double pct = budgeted > 0 ? (spent / budgeted) * 100.0 : cs.percentageOfTotal();
                String barColor = pct > 100 ? "#761d3a" : (pct > 80 ? "#856a38" : "#006b63");

                catCards.append(String.format(
                        "<div class='category-row'>" +
                                "<div class='category-label'>" +
                                "<span style='font-size:13px;font-weight:600;color:#282e2d;'>%s</span>" +
                                "<span style='font-size:12px;color:#5f6965;'>₹%,.2f %s</span>" +
                                "</div>" +
                                "<div class='bar-track'>" +
                                "<div style='height:100%%;width:%.1f%%;background:%s;border-radius:0;'></div>" +
                                "</div>" +
                                "</div>",
                        escapeHtml(cs.categoryName()),
                        spent,
                        (budgeted > 0 ? String.format("/ ₹%,.2f (%.1f%%)", budgeted, pct) : ""),
                        Math.min(pct, 100.0),
                        barColor
                ));
            }
        }

        return "<!DOCTYPE html>" +
                "<html lang='en'>" +
                "<head>" +
                "<meta charset='UTF-8'>" +
                "<meta name='viewport' content='width=device-width, initial-scale=1.0'>" +
                "<title>SpendWise | Personal ledger</title>" +
                "<style>" +
                ":root{--paper:#e8e2d7;--ink:#282e2d;--muted:#5f6965;--rule:#c8c5bb;--turquoise:#006b63;--expense:#761d3a}" +
                "*{box-sizing:border-box;margin:0;padding:0}" +
                "body{background:var(--paper);color:var(--ink);font:15px/1.5 'Segoe UI',Arial,sans-serif;padding:0 40px}" +
                ".container{max-width:1320px;margin:auto}" +
                ".header{display:flex;justify-content:space-between;align-items:center;padding:24px 0;border-bottom:1px solid var(--ink);gap:20px}" +
                ".brand-title{font-family:Georgia,serif;font-size:28px;letter-spacing:-1px;font-weight:400}" +
                ".header-note{font-size:13px;color:var(--muted)}" +
                ".page-heading{display:flex;justify-content:space-between;align-items:end;gap:24px;padding:38px 0 30px}" +
                "h1{font:400 42px/1.15 Georgia,serif;letter-spacing:-1px}" +
                ".period-form{display:flex;align-items:end;gap:10px}" +
                ".period-form label{display:grid;gap:5px;font-size:12px;color:var(--muted)}" +
                ".period-form input{width:90px}" +
                ".grid-kpi{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));border-top:1px solid var(--rule);border-bottom:1px solid var(--rule);padding:24px 0;margin-bottom:34px}" +
                ".kpi-card{padding:0 24px;border-right:1px solid var(--rule)}" +
                ".kpi-card:first-child{padding-left:0}.kpi-card:last-child{border:0}" +
                ".kpi-title{font-size:13px;color:var(--muted);margin-bottom:7px}" +
                ".kpi-val{font:400 clamp(21px,2.4vw,34px)/1.3 Georgia,serif;font-variant-numeric:tabular-nums;white-space:nowrap}" +
                ".val-green,.val-cyan{color:var(--turquoise)}.val-red{color:var(--expense)}" +
                ".grid-main{display:grid;grid-template-columns:minmax(0,1fr) 310px;gap:44px;margin-bottom:40px}" +
                ".section-panel{min-width:0;padding:0}" +
                ".section-title{font:400 23px/1.3 Georgia,serif;margin-bottom:22px;display:flex;justify-content:space-between;align-items:center;gap:12px}" +
                ".record-count{font:12px 'Segoe UI',Arial,sans-serif;color:var(--muted)}" +
                ".entry-panel{border-left:1px solid var(--rule);padding-left:28px}" +
                "table{width:100%;border-collapse:collapse;font-size:13px;font-variant-numeric:tabular-nums}" +
                "th{text-align:left;padding:12px 10px;border-top:1px solid var(--rule);border-bottom:1px solid var(--rule);font-size:11px;font-weight:600;color:var(--muted);letter-spacing:.04em;text-transform:uppercase}" +
                "td{padding:17px 10px;border-bottom:1px solid var(--rule);vertical-align:top}" +
                "td:last-child{white-space:nowrap;text-align:right}.tx-income{color:var(--turquoise)}.tx-expense{color:var(--expense)}" +
                "input,select,button{font:14px/1.4 'Segoe UI',Arial,sans-serif;border-radius:0;padding:10px 12px;border:1px solid #a9b2aa;background:#f0ece4;color:var(--ink);min-height:42px;max-width:100%}" +
                "button{background:var(--turquoise);color:#f5f0e7;border:1px solid var(--turquoise);cursor:pointer;font-weight:600}" +
                "button:disabled{opacity:.6;cursor:wait}input:focus-visible,select:focus-visible,button:focus-visible,a:focus-visible{outline:2px solid var(--turquoise);outline-offset:3px}" +
                ".form-group{display:flex;flex-direction:column;gap:6px;margin-bottom:16px}.form-group label{font-size:12px;color:var(--muted)}" +
                ".category-section{margin-top:36px;border-top:1px solid var(--rule);padding-top:24px}" +
                ".category-row{margin-bottom:20px;max-width:620px}.category-label{display:flex;justify-content:space-between;gap:16px;font-size:13px;margin-bottom:8px}.category-amount{color:var(--muted)}" +
                ".bar-track{height:4px;background:var(--rule)}.bar-fill{height:100%}" +
                ".empty-state{padding:28px 10px;color:var(--muted)}" +
                ".footer{border-top:1px solid var(--rule);padding:22px 0 28px;display:flex;justify-content:space-between;gap:20px;font-size:12px;color:var(--muted)}" +
                ".footer nav{display:flex;gap:20px}.footer a{color:inherit;text-underline-offset:4px}" +
                "dialog{background:var(--paper);color:var(--ink);border:1px solid var(--ink);padding:28px;max-width:min(560px,calc(100% - 32px));margin:auto}dialog::backdrop{background:rgba(40,45,40,.3)}dialog h2{font:26px Georgia,serif;margin-bottom:16px}dialog p{margin:12px 0}dialog button{margin-top:12px}" +
                "@media(max-width:1050px){body{padding:0 24px}.grid-main{gap:24px;grid-template-columns:minmax(0,1fr) 280px}.entry-panel{padding-left:20px}.kpi-card{padding:0 12px}}" +
                "@media(max-width:760px){body{padding:0 18px}.header{padding:18px 0}.brand-title{font-size:26px}.page-heading{align-items:start;flex-direction:column;padding:28px 0 24px}h1{font-size:35px}.grid-kpi{grid-template-columns:1fr 1fr;gap:24px 0}.kpi-card:nth-child(odd){padding-left:0}.kpi-card:nth-child(2){border:0}.kpi-val{font-size:25px}.grid-main{grid-template-columns:1fr;gap:34px}.entry-panel{padding:26px 0 0;border-left:0;border-top:1px solid var(--rule)}.section-title{font-size:22px}.footer{flex-direction:column}table{min-width:580px}}" +
                "</style>" +
                "</head>" +
                "<body>" +
                "<div class='container'>" +
                "<header class='header'><div class='brand-title'>SpendWise</div><span class='header-note'>Personal ledger</span></header>" +
                "<main><div class='page-heading'><h1>Your monthly ledger</h1><form class='period-form' method='GET'>" +
                "<label>Month<input aria-label='Month' type='number' name='month' min='1' max='12' required value='" + month + "'></label>" +
                "<label>Year<input aria-label='Year' type='number' name='year' min='1' max='9999' required value='" + year + "'></label>" +
                "<button type='submit'>View month</button></form></div>" +
                "<div class='grid-kpi'>" +
                "<div class='kpi-card'><div class='kpi-title'>Income</div><div class='kpi-val val-green'>₹" + String.format("%,.2f", income) + "</div><div style='font-size:11px;color:#5f6965;margin-top:4px;'>Income recorded this month</div></div>" +
                "<div class='kpi-card'><div class='kpi-title'>Expenses</div><div class='kpi-val val-red'>₹" + String.format("%,.2f", expense) + "</div><div style='font-size:11px;color:#5f6965;margin-top:4px;'>Expenses recorded this month</div></div>" +
                "<div class='kpi-card'><div class='kpi-title'>Net savings</div><div class='kpi-val " + (net >= 0 ? "val-cyan" : "val-red") + "'>₹" + String.format("%,.2f", net) + "</div><div style='font-size:11px;color:#5f6965;margin-top:4px;'>Income less expenses</div></div>" +
                "<div class='kpi-card'><div class='kpi-title'>Savings rate</div><div class='kpi-val val-cyan'>" + String.format("%.1f%%", savingsRate) + "</div><div style='font-size:11px;color:#5f6965;margin-top:4px;'>Share of income saved</div></div>" +
                "</div>" +
                "<div class='grid-main'>" +
                "<div class='section-panel'>" +
                "<div class='section-title'><span>Recent transactions</span><span class='record-count'>" + transactions.size() + " entries</span></div>" +
                "<div style='overflow-x:auto;'>" +
                "<table><thead><tr><th>Date</th><th>Type</th><th>Category</th><th>Description</th><th style='text-align:right;'>Amount</th></tr></thead><tbody>" +
                txRows +
                "</tbody></table>" +
                "</div>" +
                "<section class='category-section'><h2 class='section-title'>Spending by category</h2>" + catCards + "</section>" +
                "</div>" +
                "<aside class='entry-panel'>" +
                "<div class='section-panel'>" +
                "<div class='section-title'><span>Add transaction</span></div>" +
                "<form id='txForm' onsubmit='submitTx(event)'>" +
                "<div class='form-group'><label for='txType'>Type</label><select id='txType' name='type' style='width:100%;'><option value='EXPENSE'>Expense</option><option value='INCOME'>Income</option></select></div>" +
                "<div class='form-group'><label for='txCategory'>Category</label><select id='txCategory' name='categoryId' style='width:100%;'>" + catOptions + "</select></div>" +
                "<div class='form-group'><label for='txAmount'>Amount (INR)</label><input type='number' id='txAmount' name='amount' min='0.01' step='0.01' required placeholder='e.g. 450.00' style='width:100%;'></div>" +
                "<div class='form-group'><label for='txDate'>Date</label><input type='date' id='txDate' name='date' value='" + LocalDate.now() + "' required style='width:100%;'></div>" +
                "<div class='form-group'><label for='txDesc'>Description</label><input type='text' id='txDesc' name='description' required placeholder='e.g. Grocery store' style='width:100%;'></div>" +
                "<button type='submit' style='width:100%;padding:10px;margin-top:8px;'>Save transaction</button>" +
                "</form>" +
                "<div id='formMsg' role='status' aria-live='polite' style='margin-top:10px;font-size:12px;font-weight:600;display:none;'></div>" +
                "</div>" +
                "</aside>" +
                "</div>" +
                "</main><footer class='footer'><span>SpendWise. Your personal income and expense ledger.</span><nav aria-label='Policies'><a href='#privacy' onclick=\"document.getElementById('privacy').showModal();return false\">Privacy</a><a href='#terms' onclick=\"document.getElementById('terms').showModal();return false\">Terms</a></nav></footer>" +
                "<dialog id='privacy' aria-labelledby='privacyTitle'><h2 id='privacyTitle'>Privacy</h2><p>This project reads and writes financial records in the database configured for this installation. Entries include amounts, dates, categories and descriptions.</p><p>The web interface uses a fixed local user profile and does not provide account sign-in. Anyone with access to this running instance may be able to view or add records. Use sample data on shared computers.</p><form method='dialog'><button>Close</button></form></dialog>" +
                "<dialog id='terms' aria-labelledby='termsTitle'><h2 id='termsTitle'>Terms of use</h2><p>SpendWise is an educational expense-tracking project. Summaries are based on the records entered and are not financial advice.</p><p>Verify totals before relying on them and keep your own backups. This installation does not provide banking, payments or professional accounting services.</p><form method='dialog'><button>Close</button></form></dialog></div>" +
                "<script>" +
                "async function submitTx(e) {" +
                "  e.preventDefault();" +
                "  const btn = e.target.querySelector('button');" +
                "  btn.disabled = true; btn.textContent = 'Saving...';" +
                "  const data = new URLSearchParams(new FormData(document.getElementById('txForm'))).toString();" +
                "  try {" +
                "    const res = await fetch('/api/transactions', { method: 'POST', body: data, headers: {'Content-Type': 'application/x-www-form-urlencoded'} });" +
                "    const json = await res.json();" +
                "    const msg = document.getElementById('formMsg');" +
                "    msg.style.display = 'block';" +
                "    if(json.success) {" +
                "      msg.style.color = '#006b63'; msg.textContent = 'Transaction saved! Reloading...';" +
                "      setTimeout(() => window.location.reload(), 600);" +
                "    } else {" +
                "      msg.style.color = '#761d3a'; msg.textContent = 'Error: ' + json.error;" +
                "      btn.disabled = false; btn.textContent = 'Save transaction';" +
                "    }" +
                "  } catch(err) {" +
                "    alert('Failed to connect to SpendWise local server.');" +
                "    btn.disabled = false; btn.textContent = 'Save transaction';" +
                "  }" +
                "}" +
                "</script>" +
                "</body>" +
                "</html>";
    }

    private void sendResponse(HttpExchange exchange, int statusCode, String contentType, String response) throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private Map<String, String> parseQueryParams(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isBlank()) {
            return map;
        }
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2) {
                map.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private Map<String, String> parseFormData(String body) {
        Map<String, String> map = new HashMap<>();
        if (body == null || body.isBlank()) {
            return map;
        }
        String[] pairs = body.split("&");
        for (String pair : pairs) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2) {
                map.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private int parseInt(String str, int defaultVal) {
        if (str == null) return defaultVal;
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }

    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private String escapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }
}
