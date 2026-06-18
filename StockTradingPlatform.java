import javax.swing.*;
import javax.swing.table.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import javax.swing.Timer;

public class StockTradingPlatform {
    private static final String DATA_FILE = "portfolio_data.txt";
    private Market market;
    private Trader trader;
    
    public static void main(String[] args) {
        boolean useCLI = false;
        for (String arg : args) {
            if (arg.equalsIgnoreCase("--cli")) {
                useCLI = true;
                break;
            }
        }
        
        // Headless environment fallback
        if (GraphicsEnvironment.isHeadless()) {
            useCLI = true;
        }
        
        StockTradingPlatform app = new StockTradingPlatform();
        app.initialize();
        
        if (useCLI) {
            app.runCLI();
        } else {
            // Run GUI on EDT
            SwingUtilities.invokeLater(() -> {
                app.runGUI();
            });
        }
    }
    
    public void initialize() {
        market = new Market();
        trader = Storage.loadData(DATA_FILE, market);
        if (trader == null) {
            trader = new Trader("Trader 1", 10000.0); // Start with $10,000 cash
            Storage.saveData(DATA_FILE, trader);
        }
    }
    
    // ==========================================
    // DATA MODELS & BUSINESS LOGIC
    // ==========================================
    
    public static class Stock {
        private final String symbol;
        private final String name;
        private double currentPrice;
        private double previousPrice;
        private final List<Double> priceHistory;
        private static final int MAX_HISTORY = 15;
        
        public Stock(String symbol, String name, double initialPrice) {
            this.symbol = symbol;
            this.name = name;
            this.currentPrice = initialPrice;
            this.previousPrice = initialPrice;
            this.priceHistory = new ArrayList<>();
            this.priceHistory.add(initialPrice);
        }
        
        public String getSymbol() { return symbol; }
        public String getName() { return name; }
        public double getCurrentPrice() { return currentPrice; }
        public double getPreviousPrice() { return previousPrice; }
        public List<Double> getPriceHistory() { return priceHistory; }
        
        public synchronized void updatePrice(double changePercent) {
            this.previousPrice = this.currentPrice;
            this.currentPrice = Math.max(1.0, this.currentPrice * (1.0 + changePercent / 100.0));
            this.priceHistory.add(this.currentPrice);
            if (this.priceHistory.size() > MAX_HISTORY) {
                this.priceHistory.remove(0);
            }
        }
        
        public double getPriceChangePercent() {
            if (previousPrice == 0) return 0.0;
            return ((currentPrice - previousPrice) / previousPrice) * 100.0;
        }
    }
    
    public static class Holding {
        private final Stock stock;
        private int quantity;
        private double averageBuyPrice;
        
        public Holding(Stock stock, int quantity, double averageBuyPrice) {
            this.stock = stock;
            this.quantity = quantity;
            this.averageBuyPrice = averageBuyPrice;
        }
        
        public Stock getStock() { return stock; }
        public int getQuantity() { return quantity; }
        public double getAverageBuyPrice() { return averageBuyPrice; }
        
        public double getCurrentValue() {
            return quantity * stock.getCurrentPrice();
        }
        
        public double getProfitLoss() {
            return getCurrentValue() - (quantity * averageBuyPrice);
        }
        
        public double getProfitLossPercent() {
            if (averageBuyPrice == 0) return 0.0;
            return ((stock.getCurrentPrice() - averageBuyPrice) / averageBuyPrice) * 100.0;
        }
        
        public synchronized void addShares(int qty, double price) {
            double totalCost = (this.quantity * this.averageBuyPrice) + (qty * price);
            this.quantity += qty;
            this.averageBuyPrice = totalCost / this.quantity;
        }
        
        public synchronized void removeShares(int qty) {
            if (qty > this.quantity) {
                throw new IllegalArgumentException("Cannot sell more shares than held.");
            }
            this.quantity -= qty;
        }
    }
    
    public static class Transaction {
        public enum Type { BUY, SELL }
        
        private final Type type;
        private final String symbol;
        private final int quantity;
        private final double price;
        private final String timestamp;
        
        public Transaction(Type type, String symbol, int quantity, double price, String timestamp) {
            this.type = type;
            this.symbol = symbol;
            this.quantity = quantity;
            this.price = price;
            this.timestamp = timestamp;
        }
        
        public Type getType() { return type; }
        public String getSymbol() { return symbol; }
        public int getQuantity() { return quantity; }
        public double getPrice() { return price; }
        public String getTimestamp() { return timestamp; }
        
        public String toCSV() {
            return type.name() + "," + symbol + "," + quantity + "," + price + "," + timestamp;
        }
        
        public static Transaction fromCSV(String csv) {
            String[] parts = csv.split(",");
            if (parts.length < 5) return null;
            try {
                Type type = Type.valueOf(parts[0]);
                String symbol = parts[1];
                int qty = Integer.parseInt(parts[2]);
                double price = Double.parseDouble(parts[3]);
                String timestamp = parts[4];
                return new Transaction(type, symbol, qty, price, timestamp);
            } catch (Exception e) {
                return null;
            }
        }
    }
    
    public static class Portfolio {
        private double cashBalance;
        private final Map<String, Holding> holdings;
        
        public Portfolio(double initialCash) {
            this.cashBalance = initialCash;
            this.holdings = new HashMap<>();
        }
        
        public double getCashBalance() { return cashBalance; }
        public Map<String, Holding> getHoldings() { return holdings; }
        
        public synchronized boolean buyStock(Stock stock, int qty) {
            if (qty <= 0) return false;
            double cost = stock.getCurrentPrice() * qty;
            if (cashBalance < cost) return false;
            
            cashBalance -= cost;
            Holding holding = holdings.get(stock.getSymbol());
            if (holding == null) {
                holdings.put(stock.getSymbol(), new Holding(stock, qty, stock.getCurrentPrice()));
            } else {
                holding.addShares(qty, stock.getCurrentPrice());
            }
            return true;
        }
        
        public synchronized boolean sellStock(Stock stock, int qty) {
            if (qty <= 0) return false;
            Holding holding = holdings.get(stock.getSymbol());
            if (holding == null || holding.getQuantity() < qty) return false;
            
            double proceeds = stock.getCurrentPrice() * qty;
            cashBalance += proceeds;
            holding.removeShares(qty);
            
            if (holding.getQuantity() == 0) {
                holdings.remove(stock.getSymbol());
            }
            return true;
        }
        
        public double getStocksValue() {
            double total = 0;
            for (Holding h : holdings.values()) {
                total += h.getCurrentValue();
            }
            return total;
        }
        
        public double getTotalValue() {
            return cashBalance + getStocksValue();
        }
        
        public double getOverallProfitLoss() {
            double total = 0;
            for (Holding h : holdings.values()) {
                total += h.getProfitLoss();
            }
            return total;
        }
    }
    
    public static class Trader {
        private final String name;
        private final Portfolio portfolio;
        private final List<Transaction> transactions;
        
        public Trader(String name, double initialCash) {
            this.name = name;
            this.portfolio = new Portfolio(initialCash);
            this.transactions = new ArrayList<>();
        }
        
        public String getName() { return name; }
        public Portfolio getPortfolio() { return portfolio; }
        public List<Transaction> getTransactions() { return transactions; }
        
        public synchronized void addTransaction(Transaction t) {
            transactions.add(t);
        }
    }
    
    public static class Market {
        private final Map<String, Stock> stocks;
        private final Random random;
        
        public Market() {
            stocks = new LinkedHashMap<>();
            random = new Random();
            // Seed initial market stocks
            seedStock("AAPL", "Apple Inc.", 182.50);
            seedStock("MSFT", "Microsoft Corp.", 415.20);
            seedStock("GOOGL", "Alphabet Inc.", 173.80);
            seedStock("AMZN", "Amazon.com Inc.", 185.00);
            seedStock("TSLA", "Tesla Inc.", 178.60);
            seedStock("NVDA", "NVIDIA Corp.", 912.40);
            seedStock("META", "Meta Platforms", 485.30);
            seedStock("NFLX", "Netflix Inc.", 622.10);
        }
        
        private void seedStock(String symbol, String name, double price) {
            Stock s = new Stock(symbol, name, price);
            // Add some initial price history variance to make charts look dynamic on boot
            for (int i = 0; i < 10; i++) {
                double change = (random.nextDouble() * 4.0 - 1.9); // -1.9% to +2.1%
                s.updatePrice(change);
            }
            stocks.put(symbol, s);
        }
        
        public Map<String, Stock> getStocks() { return stocks; }
        public Stock getStock(String symbol) { return stocks.get(symbol.toUpperCase()); }
        
        public synchronized void fluctuatePrices() {
            for (Stock s : stocks.values()) {
                // Market fluctuation factor: random walk with slight upward bias (0.05%)
                double baseChange = random.nextGaussian() * 1.5; // Std Dev of 1.5%
                double bias = 0.05;
                double finalChange = baseChange + bias;
                s.updatePrice(finalChange);
            }
        }
    }
    
    public static class Storage {
        public static synchronized void saveData(String filename, Trader trader) {
            try (PrintWriter out = new PrintWriter(new FileWriter(filename))) {
                // Save Cash Balance
                out.println("CASH:" + trader.getPortfolio().getCashBalance());
                
                // Save Holdings
                out.print("HOLDINGS:");
                boolean first = true;
                for (Holding h : trader.getPortfolio().getHoldings().values()) {
                    if (!first) out.print(";");
                    out.print(h.getStock().getSymbol() + "," + h.getQuantity() + "," + h.getAverageBuyPrice());
                    first = false;
                }
                out.println();
                
                // Save Transactions
                for (Transaction t : trader.getTransactions()) {
                    out.println("TX:" + t.toCSV());
                }
            } catch (IOException e) {
                System.err.println("Error saving portfolio data: " + e.getMessage());
            }
        }
        
        public static synchronized Trader loadData(String filename, Market market) {
            File file = new File(filename);
            if (!file.exists()) return null;
            
            try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
                double cash = 10000.0;
                Trader trader = null;
                List<String> holdingStrings = new ArrayList<>();
                List<Transaction> txs = new ArrayList<>();
                
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("CASH:")) {
                        cash = Double.parseDouble(line.substring(5));
                        trader = new Trader("Trader 1", cash);
                    } else if (line.startsWith("HOLDINGS:")) {
                        String rawHoldings = line.substring(9).trim();
                        if (!rawHoldings.isEmpty()) {
                            String[] holdingTokens = rawHoldings.split(";");
                            for (String token : holdingTokens) {
                                if (!token.isEmpty()) {
                                    holdingStrings.add(token);
                                }
                            }
                        }
                    } else if (line.startsWith("TX:")) {
                        Transaction tx = Transaction.fromCSV(line.substring(3));
                        if (tx != null) {
                            txs.add(tx);
                        }
                    }
                }
                
                if (trader != null) {
                    // Restore Holdings
                    for (String hs : holdingStrings) {
                        String[] parts = hs.split(",");
                        if (parts.length >= 3) {
                            String symbol = parts[0];
                            int qty = Integer.parseInt(parts[1]);
                            double avgPrice = Double.parseDouble(parts[2]);
                            Stock stock = market.getStock(symbol);
                            if (stock != null) {
                                trader.getPortfolio().getHoldings().put(symbol, new Holding(stock, qty, avgPrice));
                            }
                        }
                    }
                    
                    // Restore Transactions
                    for (Transaction tx : txs) {
                        trader.addTransaction(tx);
                    }
                    return trader;
                }
            } catch (Exception e) {
                System.err.println("Error loading portfolio data: " + e.getMessage());
            }
            return null;
        }
    }
    
    // ==========================================
    // INTERFACES: COMMAND-LINE INTERFACE (CLI)
    // ==========================================
    
    public void runCLI() {
        Scanner scanner = new Scanner(System.in);
        DecimalFormat df = new DecimalFormat("$#,##0.00");
        DecimalFormat pct = new DecimalFormat("+#,##0.00%;-#,##0.00%");
        
        System.out.println("==================================================");
        System.out.println("        STOCK TRADING PLATFORM (CLI MODE)        ");
        System.out.println("==================================================");
        
        boolean running = true;
        while (running) {
            System.out.println("\n--- MAIN MENU ---");
            System.out.println("1. Display Market Stocks & Prices");
            System.out.println("2. View Portfolio Summary");
            System.out.println("3. Buy Stock");
            System.out.println("4. Sell Stock");
            System.out.println("5. View Transaction History");
            System.out.println("6. Simulate Random Market Fluctuations (Manual Step)");
            System.out.println("7. Save and Exit");
            System.out.print("Select an option (1-7): ");
            
            String choice = scanner.nextLine().trim();
            switch (choice) {
                case "1": {
                    System.out.println("\nAvailable Market Stocks:");
                    System.out.printf("%-10s %-22s %-12s %-10s\n", "Symbol", "Company Name", "Price", "Change %");
                    System.out.println("------------------------------------------------------------");
                    for (Stock s : market.getStocks().values()) {
                        double change = s.getPriceChangePercent() / 100.0;
                        String changeStr = s.getPriceChangePercent() == 0.0 ? "0.00%" : pct.format(change);
                        System.out.printf("%-10s %-22s %-12s %-10s\n", s.getSymbol(), s.getName(), df.format(s.getCurrentPrice()), changeStr);
                    }
                    break;
                }
                case "2": {
                    System.out.println("\n--- Portfolio Overview ---");
                    Portfolio p = trader.getPortfolio();
                    System.out.println("Cash Balance:   " + df.format(p.getCashBalance()));
                    System.out.println("Stocks Value:   " + df.format(p.getStocksValue()));
                    System.out.println("Net Worth:      " + df.format(p.getTotalValue()));
                    double totalPl = p.getOverallProfitLoss();
                    System.out.println("Total Earnings: " + (totalPl >= 0 ? "+" : "") + df.format(totalPl));
                    
                    System.out.println("\nYour Holdings:");
                    if (p.getHoldings().isEmpty()) {
                        System.out.println("No holdings. Go buy some stocks!");
                    } else {
                        System.out.printf("%-10s %-10s %-12s %-12s %-12s %-10s\n", "Symbol", "Quantity", "Avg Buy Px", "Cur Price", "Total Value", "Gain/Loss");
                        System.out.println("-------------------------------------------------------------------------");
                        for (Holding h : p.getHoldings().values()) {
                            double gainLoss = h.getProfitLoss();
                            String plStr = (gainLoss >= 0 ? "+" : "") + df.format(gainLoss);
                            System.out.printf("%-10s %-10d %-12s %-12s %-12s %-10s\n",
                                    h.getStock().getSymbol(),
                                    h.getQuantity(),
                                    df.format(h.getAverageBuyPrice()),
                                    df.format(h.getStock().getCurrentPrice()),
                                    df.format(h.getCurrentValue()),
                                    plStr);
                        }
                    }
                    break;
                }
                case "3": {
                    System.out.print("Enter stock symbol to BUY: ");
                    String symbol = scanner.nextLine().trim().toUpperCase();
                    Stock stock = market.getStock(symbol);
                    if (stock == null) {
                        System.out.println("Error: Stock symbol not found.");
                        break;
                    }
                    System.out.println("Stock Found: " + stock.getName() + " | Price: " + df.format(stock.getCurrentPrice()));
                    System.out.print("Enter quantity to purchase: ");
                    try {
                        int qty = Integer.parseInt(scanner.nextLine().trim());
                        if (qty <= 0) {
                            System.out.println("Error: Quantity must be a positive integer.");
                            break;
                        }
                        double cost = stock.getCurrentPrice() * qty;
                        System.out.println("Total Cost: " + df.format(cost) + " | Available Cash: " + df.format(trader.getPortfolio().getCashBalance()));
                        System.out.print("Confirm purchase? (Y/N): ");
                        String conf = scanner.nextLine().trim().toUpperCase();
                        if (conf.equals("Y") || conf.equals("YES")) {
                            boolean success = trader.getPortfolio().buyStock(stock, qty);
                            if (success) {
                                String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
                                Transaction tx = new Transaction(Transaction.Type.BUY, symbol, qty, stock.getCurrentPrice(), time);
                                trader.addTransaction(tx);
                                Storage.saveData(DATA_FILE, trader);
                                System.out.println("SUCCESS: Purchased " + qty + " shares of " + symbol + "!");
                            } else {
                                System.out.println("ERROR: Insufficient funds.");
                            }
                        } else {
                            System.out.println("Purchase cancelled.");
                        }
                    } catch (NumberFormatException e) {
                        System.out.println("Error: Invalid quantity format.");
                    }
                    break;
                }
                case "4": {
                    System.out.print("Enter stock symbol to SELL: ");
                    String symbol = scanner.nextLine().trim().toUpperCase();
                    Holding holding = trader.getPortfolio().getHoldings().get(symbol);
                    if (holding == null) {
                        System.out.println("Error: You do not own any shares of " + symbol + ".");
                        break;
                    }
                    System.out.println("Holding Found: " + holding.getQuantity() + " shares owned | Current Price: " + df.format(holding.getStock().getCurrentPrice()));
                    System.out.print("Enter quantity to sell: ");
                    try {
                        int qty = Integer.parseInt(scanner.nextLine().trim());
                        if (qty <= 0) {
                            System.out.println("Error: Quantity must be a positive integer.");
                            break;
                        }
                        if (qty > holding.getQuantity()) {
                            System.out.println("Error: You only own " + holding.getQuantity() + " shares.");
                            break;
                        }
                        double proceeds = holding.getStock().getCurrentPrice() * qty;
                        System.out.println("Total Proceeds: " + df.format(proceeds));
                        System.out.print("Confirm sell? (Y/N): ");
                        String conf = scanner.nextLine().trim().toUpperCase();
                        if (conf.equals("Y") || conf.equals("YES")) {
                            boolean success = trader.getPortfolio().sellStock(holding.getStock(), qty);
                            if (success) {
                                String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
                                Transaction tx = new Transaction(Transaction.Type.SELL, symbol, qty, holding.getStock().getCurrentPrice(), time);
                                trader.addTransaction(tx);
                                Storage.saveData(DATA_FILE, trader);
                                System.out.println("SUCCESS: Sold " + qty + " shares of " + symbol + "!");
                            } else {
                                System.out.println("ERROR: Transaction failed.");
                            }
                        } else {
                            System.out.println("Sale cancelled.");
                        }
                    } catch (NumberFormatException e) {
                        System.out.println("Error: Invalid quantity format.");
                    }
                    break;
                }
                case "5": {
                    System.out.println("\n--- Transaction History ---");
                    List<Transaction> txs = trader.getTransactions();
                    if (txs.isEmpty()) {
                        System.out.println("No recorded transactions.");
                    } else {
                        System.out.printf("%-20s %-8s %-8s %-8s %-12s\n", "Timestamp", "Type", "Symbol", "Qty", "Price");
                        System.out.println("------------------------------------------------------------");
                        for (Transaction t : txs) {
                            System.out.printf("%-20s %-8s %-8s %-8d %-12s\n",
                                    t.getTimestamp(),
                                    t.getType().name(),
                                    t.getSymbol(),
                                    t.getQuantity(),
                                    df.format(t.getPrice()));
                        }
                    }
                    break;
                }
                case "6": {
                    market.fluctuatePrices();
                    System.out.println("\n[Market simulation ticked. Prices changed randomly!]");
                    break;
                }
                case "7": {
                    Storage.saveData(DATA_FILE, trader);
                    System.out.println("Portfolio saved. Goodbye!");
                    running = false;
                    break;
                }
                default: {
                    System.out.println("Invalid option. Please enter 1-7.");
                }
            }
        }
        scanner.close();
    }
    
    // ==========================================
    // INTERFACES: SWING GRAPHICAL INTERFACE (GUI)
    // ==========================================
    
    private void runGUI() {
        JFrame frame = new JFrame("StockX | Premium Trading Simulator");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(1080, 720));
        frame.setSize(1150, 750);
        frame.setLocationRelativeTo(null);
        
        // Colors
        Color bgPrimary = new Color(15, 23, 42);     // Slate 900
        Color bgCard = new Color(30, 41, 59);        // Slate 800
        Color bgSidebar = new Color(21, 29, 45);     // Darker Slate
        Color borderCol = new Color(51, 65, 85);     // Slate 700
        Color textWhite = new Color(248, 250, 252);  // Slate 50
        Color textMuted = new Color(148, 163, 184);  // Slate 400
        Color greenAccent = new Color(16, 185, 129); // Emerald 500
        Color redAccent = new Color(239, 68, 68);    // Red 500
        Color blueAccent = new Color(59, 130, 246);   // Blue 500
        
        DecimalFormat df = new DecimalFormat("$#,##0.00");
        DecimalFormat pct = new DecimalFormat("+#,##0.00%;-#,##0.00%");
        
        // Setup Window Styling
        frame.getContentPane().setBackground(bgPrimary);
        frame.setLayout(new BorderLayout());
        
        // Toast Notification System
        JPanel toastContainer = new JPanel();
        toastContainer.setLayout(new BoxLayout(toastContainer, BoxLayout.Y_AXIS));
        toastContainer.setOpaque(false);
        JLayeredPane layeredPane = frame.getLayeredPane();
        layeredPane.add(toastContainer, JLayeredPane.POPUP_LAYER);
        frame.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                toastContainer.setBounds(frame.getWidth() - 320, 20, 280, 500);
            }
        });
        
        // Local Toast Notification Helper (Non-static to access enclosing scope safely)
        class ToastHelper {
            public void show(String title, String message, Color color) {
                RoundPanel toast = new RoundPanel(12, new Color(30, 41, 59, 230), borderCol);
                toast.setLayout(new BorderLayout(10, 5));
                toast.setBorder(BorderFactory.createEmptyBorder(10, 15, 10, 15));
                toast.setMaximumSize(new Dimension(270, 70));
                
                JPanel p = new JPanel(new GridLayout(2, 1, 2, 2));
                p.setOpaque(false);
                
                JLabel lblTitle = new JLabel(title);
                lblTitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
                lblTitle.setForeground(color);
                p.add(lblTitle);
                
                JLabel lblMsg = new JLabel(message);
                lblMsg.setFont(new Font("Segoe UI", Font.PLAIN, 11));
                lblMsg.setForeground(textWhite);
                p.add(lblMsg);
                
                toast.add(p, BorderLayout.CENTER);
                
                toastContainer.add(toast);
                toastContainer.add(Box.createVerticalStrut(10));
                toastContainer.revalidate();
                toastContainer.repaint();
                
                Timer decayTimer = new Timer(3500, ae -> {
                    toastContainer.remove(toast);
                    toastContainer.revalidate();
                    toastContainer.repaint();
                });
                decayTimer.setRepeats(false);
                decayTimer.start();
            }
        }
        final ToastHelper toast = new ToastHelper();
        
        // Navigation Cards Setup
        CardLayout cardLayout = new CardLayout();
        JPanel centerCards = new JPanel(cardLayout);
        centerCards.setOpaque(false);
        
        // Shared Labels for Header Metrics
        JLabel lblHeaderNetWorth = new JLabel(df.format(trader.getPortfolio().getTotalValue()));
        lblHeaderNetWorth.setFont(new Font("Segoe UI", Font.BOLD, 22));
        lblHeaderNetWorth.setForeground(textWhite);
        
        JLabel lblHeaderCash = new JLabel(df.format(trader.getPortfolio().getCashBalance()));
        lblHeaderCash.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblHeaderCash.setForeground(greenAccent);
        
        JLabel lblHeaderMarketStatus = new JLabel("● SIMULATION ACTIVE");
        lblHeaderMarketStatus.setFont(new Font("Segoe UI", Font.BOLD, 10));
        lblHeaderMarketStatus.setForeground(greenAccent);
        
        // Custom Table Rendering Components
        TableCellRenderer gainLossCellRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                if (value instanceof Number) {
                    double val = ((Number) value).doubleValue();
                    if (val > 0) {
                        setForeground(greenAccent);
                        setText(df.format(val));
                    } else if (val < 0) {
                        setForeground(redAccent);
                        setText(df.format(val));
                    } else {
                        setForeground(textWhite);
                        setText(df.format(val));
                    }
                } else if (value instanceof String) {
                    String strStr = (String) value;
                    if (strStr.startsWith("+")) {
                        setForeground(greenAccent);
                    } else if (strStr.startsWith("-")) {
                        setForeground(redAccent);
                    } else {
                        setForeground(textWhite);
                    }
                }
                return this;
            }
        };
        
        TableCellRenderer pctCellRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                if (value instanceof Number) {
                    double val = ((Number) value).doubleValue();
                    double valFormatted = val / 100.0;
                    if (val > 0) {
                        setForeground(greenAccent);
                        setText(pct.format(valFormatted));
                    } else if (val < 0) {
                        setForeground(redAccent);
                        setText(pct.format(valFormatted));
                    } else {
                        setForeground(textMuted);
                        setText("0.00%");
                    }
                }
                return this;
            }
        };
        
        TableCellRenderer defaultRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setForeground(textWhite);
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                return this;
            }
        };
        
        // ----------------------------------------------------
        // CARD 1: MARKET DASHBOARD
        // ----------------------------------------------------
        JPanel cardDashboard = new JPanel(new GridBagLayout());
        cardDashboard.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        gbc.insets = new Insets(10, 10, 10, 10);
        
        // Stock Live Table
        String[] marketCols = {"Symbol", "Company", "Current Price", "Daily Change %"};
        DefaultTableModel marketModel = new DefaultTableModel(marketCols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) { return false; }
        };
        
        // Populate live market model
        for (Stock s : market.getStocks().values()) {
            marketModel.addRow(new Object[]{s.getSymbol(), s.getName(), s.getCurrentPrice(), s.getPriceChangePercent()});
        }
        
        JTable marketTable = new JTable(marketModel);
        marketTable.setBackground(bgCard);
        marketTable.setForeground(textWhite);
        marketTable.setGridColor(borderCol);
        marketTable.setRowHeight(38);
        marketTable.setSelectionBackground(new Color(59, 130, 246, 60));
        marketTable.setSelectionForeground(textWhite);
        marketTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        marketTable.getTableHeader().setBackground(bgSidebar);
        marketTable.getTableHeader().setForeground(textMuted);
        marketTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        marketTable.getTableHeader().setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderCol));
        
        marketTable.getColumnModel().getColumn(0).setCellRenderer(defaultRenderer);
        marketTable.getColumnModel().getColumn(1).setCellRenderer(defaultRenderer);
        
        TableCellRenderer priceRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setForeground(textWhite);
                setText(df.format(value));
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                return this;
            }
        };
        marketTable.getColumnModel().getColumn(2).setCellRenderer(priceRenderer);
        marketTable.getColumnModel().getColumn(3).setCellRenderer(pctCellRenderer);
        
        JScrollPane scrollMarket = new JScrollPane(marketTable);
        scrollMarket.setBackground(bgCard);
        scrollMarket.getViewport().setBackground(bgCard);
        scrollMarket.setBorder(BorderFactory.createLineBorder(borderCol));
        
        // Right Side: Stock Detail & Trading Panel
        RoundPanel rightDetailPanel = new RoundPanel(16, bgCard, borderCol);
        rightDetailPanel.setLayout(new BorderLayout(15, 15));
        rightDetailPanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        
        JLabel lblDetailName = new JLabel("Select a stock to trade");
        lblDetailName.setFont(new Font("Segoe UI", Font.BOLD, 18));
        lblDetailName.setForeground(textWhite);
        
        JLabel lblDetailSymbolPrice = new JLabel("$0.00 (0.00%)");
        lblDetailSymbolPrice.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblDetailSymbolPrice.setForeground(textMuted);
        
        JPanel detailHeader = new JPanel(new GridLayout(2, 1, 5, 5));
        detailHeader.setOpaque(false);
        detailHeader.add(lblDetailName);
        detailHeader.add(lblDetailSymbolPrice);
        
        // Custom Sparkline details chart (larger)
        List<Double> placeholderHistory = new ArrayList<>(Arrays.asList(0.0, 0.0));
        SparklinePanel chartPanel = new SparklinePanel(placeholderHistory);
        chartPanel.setPreferredSize(new Dimension(300, 180));
        chartPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(BorderFactory.createLineBorder(borderCol), "PRICE TREND", TitledBorder.LEFT, TitledBorder.TOP, new Font("Segoe UI", Font.BOLD, 10), textMuted),
                BorderFactory.createEmptyBorder(10, 10, 10, 10)
        ));
        
        // Trade Form Box
        JPanel tradeBox = new JPanel(new GridBagLayout());
        tradeBox.setOpaque(false);
        GridBagConstraints tGbc = new GridBagConstraints();
        tGbc.fill = GridBagConstraints.HORIZONTAL;
        tGbc.insets = new Insets(8, 8, 8, 8);
        
        JLabel lblQty = new JLabel("Shares Quantity:");
        lblQty.setForeground(textWhite);
        lblQty.setFont(new Font("Segoe UI", Font.BOLD, 13));
        tGbc.gridx = 0; tGbc.gridy = 0; tGbc.weightx = 0.3;
        tradeBox.add(lblQty, tGbc);
        
        JTextField txtQty = new JTextField("10");
        txtQty.setBackground(bgPrimary);
        txtQty.setForeground(textWhite);
        txtQty.setCaretColor(textWhite);
        txtQty.setBorder(BorderFactory.createLineBorder(borderCol));
        txtQty.setFont(new Font("Segoe UI", Font.BOLD, 14));
        txtQty.setHorizontalAlignment(JTextField.CENTER);
        tGbc.gridx = 1; tGbc.gridy = 0; tGbc.weightx = 0.7;
        tradeBox.add(txtQty, tGbc);
        
        JLabel lblEstCostStr = new JLabel("Est. Total Value:");
        lblEstCostStr.setForeground(textMuted);
        lblEstCostStr.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        tGbc.gridx = 0; tGbc.gridy = 1; tGbc.weightx = 0.3;
        tradeBox.add(lblEstCostStr, tGbc);
        
        JLabel lblEstCost = new JLabel("$0.00");
        lblEstCost.setForeground(textWhite);
        lblEstCost.setFont(new Font("Segoe UI", Font.BOLD, 14));
        tGbc.gridx = 1; tGbc.gridy = 1; tGbc.weightx = 0.7;
        tradeBox.add(lblEstCost, tGbc);
        
        FlatButton btnBuy = new FlatButton("BUY SHARES", greenAccent, greenAccent.brighter(), textWhite);
        FlatButton btnSell = new FlatButton("SELL SHARES", redAccent, redAccent.brighter(), textWhite);
        
        JPanel tradeButtons = new JPanel(new GridLayout(1, 2, 10, 0));
        tradeButtons.setOpaque(false);
        tradeButtons.add(btnBuy);
        tradeButtons.add(btnSell);
        
        tGbc.gridx = 0; tGbc.gridy = 2; tGbc.gridwidth = 2; tGbc.weightx = 1.0;
        tradeBox.add(tradeButtons, tGbc);
        
        rightDetailPanel.add(detailHeader, BorderLayout.NORTH);
        rightDetailPanel.add(chartPanel, BorderLayout.CENTER);
        rightDetailPanel.add(tradeBox, BorderLayout.SOUTH);
        
        // Assemble Dashboard Grid Layout
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.55; gbc.weighty = 1.0;
        cardDashboard.add(scrollMarket, gbc);
        
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 0.45; gbc.weighty = 1.0;
        cardDashboard.add(rightDetailPanel, gbc);
        
        centerCards.add(cardDashboard, "DASHBOARD");
        
        // ----------------------------------------------------
        // CARD 2: MY PORTFOLIO
        // ----------------------------------------------------
        JPanel cardPortfolio = new JPanel(new BorderLayout(15, 15));
        cardPortfolio.setOpaque(false);
        cardPortfolio.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        // Metrics Summary Cards row
        JPanel portfolioHeaderGrid = new JPanel(new GridLayout(1, 3, 15, 0));
        portfolioHeaderGrid.setOpaque(false);
        portfolioHeaderGrid.setPreferredSize(new Dimension(800, 90));
        
        class MetricCard extends RoundPanel {
            private final JLabel valLabel;
            private final JLabel plLabel;
            public MetricCard(String title, String val, String pl) {
                super(16, bgCard, borderCol);
                setLayout(new BorderLayout(5, 5));
                setBorder(BorderFactory.createEmptyBorder(12, 15, 12, 15));
                
                JLabel titleLbl = new JLabel(title.toUpperCase());
                titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 10));
                titleLbl.setForeground(textMuted);
                
                valLabel = new JLabel(val);
                valLabel.setFont(new Font("Segoe UI", Font.BOLD, 18));
                valLabel.setForeground(textWhite);
                
                plLabel = new JLabel(pl);
                plLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
                
                add(titleLbl, BorderLayout.NORTH);
                add(valLabel, BorderLayout.CENTER);
                add(plLabel, BorderLayout.SOUTH);
            }
            public void updateValues(String val, String pl, Color plColor) {
                valLabel.setText(val);
                plLabel.setText(pl);
                plLabel.setForeground(plColor);
            }
        }
        
        MetricCard cardCash = new MetricCard("AVAILABLE CASH", df.format(trader.getPortfolio().getCashBalance()), "Liquid assets");
        cardCash.plLabel.setForeground(textMuted);
        
        MetricCard cardAssets = new MetricCard("STOCK HOLDINGS", df.format(trader.getPortfolio().getStocksValue()), "Equities market value");
        cardAssets.plLabel.setForeground(textMuted);
        
        double overallPl = trader.getPortfolio().getOverallProfitLoss();
        String overallPlStr = (overallPl >= 0 ? "+" : "") + df.format(overallPl);
        Color plColor = overallPl >= 0 ? greenAccent : redAccent;
        MetricCard cardNetWorth = new MetricCard("TOTAL PORTFOLIO VALUE", df.format(trader.getPortfolio().getTotalValue()), overallPlStr + " Net Return");
        cardNetWorth.plLabel.setForeground(plColor);
        
        portfolioHeaderGrid.add(cardCash);
        portfolioHeaderGrid.add(cardAssets);
        portfolioHeaderGrid.add(cardNetWorth);
        
        cardPortfolio.add(portfolioHeaderGrid, BorderLayout.NORTH);
        
        // Assets Composition Bar Indicator (Visualizer of Cash vs Stock allocation)
        class AllocationBar extends JPanel {
            private double cashPct = 1.0; // Starts 100% cash
            
            public AllocationBar() {
                setPreferredSize(new Dimension(800, 30));
                setOpaque(false);
            }
            
            public void setAllocation(double cash, double stocks) {
                double total = cash + stocks;
                if (total == 0) {
                    this.cashPct = 1.0;
                } else {
                    this.cashPct = cash / total;
                }
                repaint();
            }
            
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                
                int w = getWidth();
                int h = getHeight();
                int radius = 10;
                
                // Draw total background
                g2.setColor(bgCard);
                g2.fillRoundRect(0, 0, w, h, radius, radius);
                
                int cashWidth = (int) (w * cashPct);
                
                // Draw Cash (Blue Accent)
                if (cashWidth > 0) {
                    g2.setColor(blueAccent);
                    if (cashWidth >= w - 1) {
                        g2.fillRoundRect(0, 0, w, h, radius, radius);
                    } else {
                        // Round left corners
                        g2.fillRoundRect(0, 0, cashWidth + radius, h, radius, radius);
                        // Clip right side
                        g2.setColor(bgCard);
                        g2.fillRect(cashWidth, 0, w - cashWidth, h);
                    }
                }
                
                // Draw Stocks (Emerald Green Accent)
                int stockWidth = w - cashWidth;
                if (stockWidth > 0) {
                    g2.setColor(greenAccent);
                    if (cashWidth == 0) {
                        g2.fillRoundRect(0, 0, w, h, radius, radius);
                    } else {
                        g2.fillRoundRect(cashWidth - radius, 0, stockWidth + radius, h, radius, radius);
                        // Re-fill cash intersection
                        g2.setColor(blueAccent);
                        g2.fillRoundRect(0, 0, cashWidth, h, radius, radius);
                    }
                }
                
                // Text overlays
                g2.setFont(new Font("Segoe UI", Font.BOLD, 10));
                g2.setColor(textWhite);
                
                String cashStr = String.format("Cash: %.1f%%", cashPct * 100);
                String stockStr = String.format("Stocks: %.1f%%", (1.0 - cashPct) * 100);
                
                if (cashWidth > 80) {
                    g2.drawString(cashStr, 15, h / 2 + 4);
                }
                if (stockWidth > 80) {
                    g2.drawString(stockStr, w - 100, h / 2 + 4);
                }
            }
        }
        
        final AllocationBar allocationBar = new AllocationBar();
        
        // Holdings Table
        String[] holdingsCols = {"Symbol", "Holding Qty", "Avg Buy Price", "Current Price", "Market Value", "Net Return", "Return %"};
        DefaultTableModel holdingsModel = new DefaultTableModel(holdingsCols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) { return false; }
        };
        
        JTable holdingsTable = new JTable(holdingsModel);
        holdingsTable.setBackground(bgCard);
        holdingsTable.setForeground(textWhite);
        holdingsTable.setGridColor(borderCol);
        holdingsTable.setRowHeight(38);
        holdingsTable.setSelectionBackground(new Color(59, 130, 246, 60));
        holdingsTable.setSelectionForeground(textWhite);
        holdingsTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        holdingsTable.getTableHeader().setBackground(bgSidebar);
        holdingsTable.getTableHeader().setForeground(textMuted);
        holdingsTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        holdingsTable.getTableHeader().setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderCol));
        
        holdingsTable.getColumnModel().getColumn(0).setCellRenderer(defaultRenderer);
        holdingsTable.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setForeground(textWhite);
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                return this;
            }
        });
        holdingsTable.getColumnModel().getColumn(2).setCellRenderer(priceRenderer);
        holdingsTable.getColumnModel().getColumn(3).setCellRenderer(priceRenderer);
        holdingsTable.getColumnModel().getColumn(4).setCellRenderer(priceRenderer);
        holdingsTable.getColumnModel().getColumn(5).setCellRenderer(gainLossCellRenderer);
        holdingsTable.getColumnModel().getColumn(6).setCellRenderer(pctCellRenderer);
        
        JScrollPane scrollHoldings = new JScrollPane(holdingsTable);
        scrollHoldings.setBackground(bgCard);
        scrollHoldings.getViewport().setBackground(bgCard);
        scrollHoldings.setBorder(BorderFactory.createLineBorder(borderCol));
        
        JPanel midPanel = new JPanel(new BorderLayout(10, 10));
        midPanel.setOpaque(false);
        
        JPanel labelAllocPanel = new JPanel(new BorderLayout());
        labelAllocPanel.setOpaque(false);
        JLabel allocLabel = new JLabel("PORTFOLIO ASSETS DISTRIBUTION");
        allocLabel.setFont(new Font("Segoe UI", Font.BOLD, 10));
        allocLabel.setForeground(textMuted);
        labelAllocPanel.add(allocLabel, BorderLayout.NORTH);
        labelAllocPanel.add(allocationBar, BorderLayout.CENTER);
        
        midPanel.add(labelAllocPanel, BorderLayout.NORTH);
        midPanel.add(scrollHoldings, BorderLayout.CENTER);
        
        cardPortfolio.add(midPanel, BorderLayout.CENTER);
        
        centerCards.add(cardPortfolio, "PORTFOLIO");
        
        // ----------------------------------------------------
        // CARD 3: TRANSACTION LOG
        // ----------------------------------------------------
        JPanel cardTransactions = new JPanel(new BorderLayout(15, 15));
        cardTransactions.setOpaque(false);
        cardTransactions.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        JLabel txHeader = new JLabel("TRANSACTION LOG HISTORY");
        txHeader.setFont(new Font("Segoe UI", Font.BOLD, 14));
        txHeader.setForeground(textWhite);
        cardTransactions.add(txHeader, BorderLayout.NORTH);
        
        String[] txCols = {"Timestamp", "Type", "Symbol", "Quantity", "Price Per Share", "Total Amount"};
        DefaultTableModel txModel = new DefaultTableModel(txCols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) { return false; }
        };
        
        // Populate tx log
        for (Transaction t : trader.getTransactions()) {
            double totalAmt = t.getQuantity() * t.getPrice();
            txModel.addRow(new Object[]{t.getTimestamp(), t.getType().name(), t.getSymbol(), t.getQuantity(), t.getPrice(), totalAmt});
        }
        
        JTable txTable = new JTable(txModel);
        txTable.setBackground(bgCard);
        txTable.setForeground(textWhite);
        txTable.setGridColor(borderCol);
        txTable.setRowHeight(35);
        txTable.setSelectionBackground(new Color(59, 130, 246, 60));
        txTable.setSelectionForeground(textWhite);
        txTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        txTable.getTableHeader().setBackground(bgSidebar);
        txTable.getTableHeader().setForeground(textMuted);
        txTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        txTable.getTableHeader().setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderCol));
        
        txTable.getColumnModel().getColumn(0).setCellRenderer(defaultRenderer);
        txTable.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                String type = (String) value;
                if (type.equals("BUY")) {
                    setForeground(greenAccent);
                } else {
                    setForeground(redAccent);
                }
                return this;
            }
        });
        txTable.getColumnModel().getColumn(2).setCellRenderer(defaultRenderer);
        txTable.getColumnModel().getColumn(3).setCellRenderer(defaultRenderer);
        txTable.getColumnModel().getColumn(4).setCellRenderer(priceRenderer);
        txTable.getColumnModel().getColumn(5).setCellRenderer(priceRenderer);
        
        JScrollPane scrollTx = new JScrollPane(txTable);
        scrollTx.setBackground(bgCard);
        scrollTx.getViewport().setBackground(bgCard);
        scrollTx.setBorder(BorderFactory.createLineBorder(borderCol));
        cardTransactions.add(scrollTx, BorderLayout.CENTER);
        
        centerCards.add(cardTransactions, "TRANSACTIONS");
        
        // ----------------------------------------------------
        // UI HELPERS & DYNAMIC UPDATE ACTIONS (Non-static)
        // ----------------------------------------------------
        class UIUpdater {
            public void refreshPortfolioView() {
                Portfolio p = trader.getPortfolio();
                double cash = p.getCashBalance();
                double stocks = p.getStocksValue();
                double netWorth = p.getTotalValue();
                double pl = p.getOverallProfitLoss();
                
                // Update Top Header metrics
                lblHeaderNetWorth.setText(df.format(netWorth));
                lblHeaderCash.setText(df.format(cash));
                
                // Update Portfolio Tab card metrics
                cardCash.updateValues(df.format(cash), "Liquid assets", textMuted);
                cardAssets.updateValues(df.format(stocks), "Equities market value", textMuted);
                
                String plStr = (pl >= 0 ? "+" : "") + df.format(pl);
                Color c = pl >= 0 ? greenAccent : redAccent;
                cardNetWorth.updateValues(df.format(netWorth), plStr + " Net Return", c);
                
                // Refresh allocation visualizer
                allocationBar.setAllocation(cash, stocks);
                
                // Rebuild Holdings table rows
                holdingsModel.setRowCount(0);
                for (Holding h : p.getHoldings().values()) {
                    holdingsModel.addRow(new Object[]{
                            h.getStock().getSymbol(),
                            h.getQuantity(),
                            h.getAverageBuyPrice(),
                            h.getStock().getCurrentPrice(),
                            h.getCurrentValue(),
                            h.getProfitLoss(),
                            h.getProfitLossPercent()
                    });
                }
            }
            
            public void refreshMarketView() {
                int selectedRow = marketTable.getSelectedRow();
                String selectedSymbol = null;
                if (selectedRow >= 0) {
                    selectedSymbol = (String) marketModel.getValueAt(selectedRow, 0);
                }
                
                marketModel.setRowCount(0);
                for (Stock s : market.getStocks().values()) {
                    marketModel.addRow(new Object[]{
                            s.getSymbol(),
                            s.getName(),
                            s.getCurrentPrice(),
                            s.getPriceChangePercent()
                    });
                }
                
                // Restore selection if any
                if (selectedSymbol != null) {
                    for (int i = 0; i < marketModel.getRowCount(); i++) {
                        if (marketModel.getValueAt(i, 0).equals(selectedSymbol)) {
                            marketTable.setRowSelectionInterval(i, i);
                            break;
                        }
                    }
                }
            }
            
            public void appendTransactionLog(Transaction tx) {
                double total = tx.getQuantity() * tx.getPrice();
                txModel.insertRow(0, new Object[]{
                        tx.getTimestamp(),
                        tx.getType().name(),
                        tx.getSymbol(),
                        tx.getQuantity(),
                        tx.getPrice(),
                        total
                });
            }
        }
        final UIUpdater uiUpdater = new UIUpdater();
        
        // Stock Selection Event
        marketTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = marketTable.getSelectedRow();
                if (row >= 0) {
                    String sym = (String) marketModel.getValueAt(row, 0);
                    Stock s = market.getStock(sym);
                    if (s != null) {
                        lblDetailName.setText(s.getName() + " (" + s.getSymbol() + ")");
                        double change = s.getPriceChangePercent() / 100.0;
                        String sign = s.getPriceChangePercent() >= 0 ? "+" : "";
                        lblDetailSymbolPrice.setText(df.format(s.getCurrentPrice()) + " (" + sign + pct.format(change) + ")");
                        lblDetailSymbolPrice.setForeground(s.getPriceChangePercent() >= 0 ? greenAccent : redAccent);
                        
                        // Update Sparkline Chart
                        chartPanel.setData(s.getPriceHistory());
                        
                        // Update trade cost calc
                        try {
                            String text = txtQty.getText().trim();
                            if (text.isEmpty()) {
                                lblEstCost.setText("$0.00");
                            } else {
                                int qty = Integer.parseInt(text);
                                lblEstCost.setText(df.format(qty * s.getCurrentPrice()));
                            }
                        } catch (NumberFormatException ex) {
                            lblEstCost.setText("$0.00");
                        }
                    }
                }
            }
        });
        
        // Input text listener for auto-updating price estimate cost
        txtQty.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                int row = marketTable.getSelectedRow();
                if (row >= 0) {
                    String sym = (String) marketModel.getValueAt(row, 0);
                    Stock s = market.getStock(sym);
                    if (s != null) {
                        try {
                            String text = txtQty.getText().trim();
                            if (text.isEmpty()) {
                                lblEstCost.setText("$0.00");
                                return;
                            }
                            int qty = Integer.parseInt(text);
                            if (qty <= 0) {
                                lblEstCost.setText("Invalid Qty");
                            } else {
                                lblEstCost.setText(df.format(qty * s.getCurrentPrice()));
                            }
                        } catch (NumberFormatException ex) {
                            lblEstCost.setText("Invalid Qty");
                        }
                    }
                }
            }
        });
        
        // BUY BUTTON ACTION
        btnBuy.addActionListener(ae -> {
            int row = marketTable.getSelectedRow();
            if (row < 0) {
                toast.show("Trading Error", "Please select a stock from the market table first.", redAccent);
                return;
            }
            String sym = (String) marketModel.getValueAt(row, 0);
            Stock s = market.getStock(sym);
            if (s == null) return;
            
            try {
                int qty = Integer.parseInt(txtQty.getText().trim());
                if (qty <= 0) {
                    toast.show("Quantity Error", "Please enter a positive integer quantity.", redAccent);
                    return;
                }
                
                boolean ok = trader.getPortfolio().buyStock(s, qty);
                if (ok) {
                    String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
                    Transaction tx = new Transaction(Transaction.Type.BUY, sym, qty, s.getCurrentPrice(), time);
                    trader.addTransaction(tx);
                    Storage.saveData(DATA_FILE, trader);
                    
                    uiUpdater.refreshPortfolioView();
                    uiUpdater.appendTransactionLog(tx);
                    toast.show("Order Executed", "Bought " + qty + " shares of " + sym + " successfully!", greenAccent);
                    
                    // Refresh Detail Prices
                    double change = s.getPriceChangePercent() / 100.0;
                    String sign = s.getPriceChangePercent() >= 0 ? "+" : "";
                    lblDetailSymbolPrice.setText(df.format(s.getCurrentPrice()) + " (" + sign + pct.format(change) + ")");
                } else {
                    toast.show("Insufficient Funds", "You do not have enough cash to complete this purchase.", redAccent);
                }
            } catch (NumberFormatException ex) {
                toast.show("Format Error", "Quantity must be a valid integer number.", redAccent);
            }
        });
        
        // SELL BUTTON ACTION
        btnSell.addActionListener(ae -> {
            int row = marketTable.getSelectedRow();
            if (row < 0) {
                toast.show("Trading Error", "Please select a stock from the market table first.", redAccent);
                return;
            }
            String sym = (String) marketModel.getValueAt(row, 0);
            Stock s = market.getStock(sym);
            if (s == null) return;
            
            try {
                int qty = Integer.parseInt(txtQty.getText().trim());
                if (qty <= 0) {
                    toast.show("Quantity Error", "Please enter a positive integer quantity.", redAccent);
                    return;
                }
                
                boolean ok = trader.getPortfolio().sellStock(s, qty);
                if (ok) {
                    String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
                    Transaction tx = new Transaction(Transaction.Type.SELL, sym, qty, s.getCurrentPrice(), time);
                    trader.addTransaction(tx);
                    Storage.saveData(DATA_FILE, trader);
                    
                    uiUpdater.refreshPortfolioView();
                    uiUpdater.appendTransactionLog(tx);
                    toast.show("Order Executed", "Sold " + qty + " shares of " + sym + " successfully!", redAccent);
                    
                    // Refresh Detail Prices
                    double change = s.getPriceChangePercent() / 100.0;
                    String sign = s.getPriceChangePercent() >= 0 ? "+" : "";
                    lblDetailSymbolPrice.setText(df.format(s.getCurrentPrice()) + " (" + sign + pct.format(change) + ")");
                } else {
                    toast.show("Insufficient Shares", "You do not own enough shares of " + sym + " to sell.", redAccent);
                }
            } catch (NumberFormatException ex) {
                toast.show("Format Error", "Quantity must be a valid integer number.", redAccent);
            }
        });
        
        // Pre-select first stock
        if (marketTable.getRowCount() > 0) {
            marketTable.setRowSelectionInterval(0, 0);
        }
        
        // Refresh portfolio on startup
        uiUpdater.refreshPortfolioView();
        
        // ----------------------------------------------------
        // SIDEBAR NAVIGATION PANEL
        // ----------------------------------------------------
        JPanel sidebar = new JPanel(new GridBagLayout());
        sidebar.setBackground(bgSidebar);
        sidebar.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, borderCol));
        
        GridBagConstraints sGbc = new GridBagConstraints();
        sGbc.fill = GridBagConstraints.HORIZONTAL;
        sGbc.insets = new Insets(10, 15, 10, 15);
        sGbc.gridx = 0;
        
        // App Title Logo Banner
        JLabel lblLogo = new JLabel("STOCKX");
        lblLogo.setFont(new Font("Segoe UI", Font.BOLD, 24));
        lblLogo.setForeground(blueAccent);
        lblLogo.setHorizontalAlignment(SwingConstants.CENTER);
        
        JLabel lblSubtitle = new JLabel("TRADING PORTAL");
        lblSubtitle.setFont(new Font("Segoe UI", Font.BOLD, 9));
        lblSubtitle.setForeground(textMuted);
        lblSubtitle.setHorizontalAlignment(SwingConstants.CENTER);
        
        JPanel logoPanel = new JPanel(new GridLayout(2, 1));
        logoPanel.setOpaque(false);
        logoPanel.add(lblLogo);
        logoPanel.add(lblSubtitle);
        
        sGbc.gridy = 0;
        sGbc.insets = new Insets(25, 15, 30, 15);
        sidebar.add(logoPanel, sGbc);
        
        // Nav Buttons
        Color navNormal = bgSidebar;
        Color navHover = bgCard;
        Color navActive = new Color(59, 130, 246, 40);
        
        class NavButton extends JButton {
            private boolean active = false;
            public NavButton(String text) {
                super(text);
                setFont(new Font("Segoe UI", Font.BOLD, 12));
                setForeground(textMuted);
                setContentAreaFilled(false);
                setFocusPainted(false);
                setBorderPainted(false);
                setHorizontalAlignment(SwingConstants.LEFT);
                setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 18));
                setCursor(new Cursor(Cursor.HAND_CURSOR));
                
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseEntered(MouseEvent e) {
                        if (!active) setBackground(navHover);
                    }
                    @Override
                    public void mouseExited(MouseEvent e) {
                        if (!active) setBackground(navNormal);
                    }
                });
                setBackground(navNormal);
            }
            
            public void setActive(boolean active) {
                this.active = active;
                if (active) {
                    setBackground(navActive);
                    setForeground(textWhite);
                    setBorder(BorderFactory.createMatteBorder(0, 4, 0, 0, blueAccent));
                } else {
                    setBackground(navNormal);
                    setForeground(textMuted);
                    setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 18));
                }
                repaint();
            }
            
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                super.paintComponent(g);
            }
        }
        
        NavButton btnNavDash = new NavButton("MARKET DASHBOARD");
        NavButton btnNavPort = new NavButton("MY PORTFOLIO");
        NavButton btnNavTxs = new NavButton("TRANSACTION HISTORY");
        
        btnNavDash.setActive(true); // Default active
        
        btnNavDash.addActionListener(e -> {
            btnNavDash.setActive(true);
            btnNavPort.setActive(false);
            btnNavTxs.setActive(false);
            cardLayout.show(centerCards, "DASHBOARD");
        });
        
        btnNavPort.addActionListener(e -> {
            btnNavDash.setActive(false);
            btnNavPort.setActive(true);
            btnNavTxs.setActive(false);
            uiUpdater.refreshPortfolioView();
            cardLayout.show(centerCards, "PORTFOLIO");
        });
        
        btnNavTxs.addActionListener(e -> {
            btnNavDash.setActive(false);
            btnNavPort.setActive(false);
            btnNavTxs.setActive(true);
            cardLayout.show(centerCards, "TRANSACTIONS");
        });
        
        sGbc.insets = new Insets(5, 10, 5, 10);
        sGbc.gridy = 1; sidebar.add(btnNavDash, sGbc);
        sGbc.gridy = 2; sidebar.add(btnNavPort, sGbc);
        sGbc.gridy = 3; sidebar.add(btnNavTxs, sGbc);
        
        // Sidebar spacer pushes content to the bottom
        sGbc.gridy = 4;
        sGbc.weighty = 1.0;
        sidebar.add(Box.createVerticalGlue(), sGbc);
        
        // Manual simulation manual trigger in sidebar
        FlatButton btnManualSim = new FlatButton("TICK SIMULATION", bgCard, borderCol, textWhite);
        btnManualSim.setFont(new Font("Segoe UI", Font.BOLD, 10));
        btnManualSim.setBorder(BorderFactory.createLineBorder(borderCol));
        
        sGbc.gridy = 5;
        sGbc.weighty = 0.0;
        sGbc.insets = new Insets(10, 15, 20, 15);
        sidebar.add(btnManualSim, sGbc);
        
        // ----------------------------------------------------
        // TOP HEADER BAR PANEL
        // ----------------------------------------------------
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(bgSidebar);
        header.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderCol));
        header.setPreferredSize(new Dimension(1000, 65));
        header.setBorder(BorderFactory.createCompoundBorder(
                header.getBorder(),
                BorderFactory.createEmptyBorder(0, 25, 0, 25)
        ));
        
        JPanel headerLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 18));
        headerLeft.setOpaque(false);
        JLabel lblHeadValTitle = new JLabel("NET WORTH:");
        lblHeadValTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        lblHeadValTitle.setForeground(textMuted);
        
        headerLeft.add(lblHeadValTitle);
        headerLeft.add(lblHeaderNetWorth);
        
        JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 15, 18));
        headerRight.setOpaque(false);
        
        JLabel lblCashTitle = new JLabel("AVAILABLE CASH:");
        lblCashTitle.setFont(new Font("Segoe UI", Font.BOLD, 10));
        lblCashTitle.setForeground(textMuted);
        
        headerRight.add(lblCashTitle);
        headerRight.add(lblHeaderCash);
        headerRight.add(Box.createHorizontalStrut(10));
        headerRight.add(lblHeaderMarketStatus);
        
        header.add(headerLeft, BorderLayout.WEST);
        header.add(headerRight, BorderLayout.EAST);
        
        // Add to main frame container
        frame.add(sidebar, BorderLayout.WEST);
        
        JPanel bodyContainer = new JPanel(new BorderLayout());
        bodyContainer.setOpaque(false);
        bodyContainer.add(header, BorderLayout.NORTH);
        bodyContainer.add(centerCards, BorderLayout.CENTER);
        
        frame.add(bodyContainer, BorderLayout.CENTER);
        
        // ----------------------------------------------------
        // SIMULATION TIMER IMPLEMENTATION (EVERY 8 SECONDS)
        // ----------------------------------------------------
        Timer marketTimer = new Timer(8000, new ActionListener() {
            private int tickCount = 0;
            @Override
            public void actionPerformed(ActionEvent e) {
                // Flash the market simulation status dot
                tickCount++;
                if (tickCount % 2 == 0) {
                    lblHeaderMarketStatus.setForeground(greenAccent.darker());
                } else {
                    lblHeaderMarketStatus.setForeground(greenAccent);
                }
                
                // Cache prices before fluctuation to identify large moves
                Map<String, Double> oldPrices = new HashMap<>();
                for (Stock s : market.getStocks().values()) {
                    oldPrices.put(s.getSymbol(), s.getCurrentPrice());
                }
                
                // Fluctuate prices
                market.fluctuatePrices();
                
                // Refresh UI Elements
                uiUpdater.refreshMarketView();
                uiUpdater.refreshPortfolioView();
                
                // Check for large fluctuations to notify user
                for (Stock s : market.getStocks().values()) {
                    Double oldPxVal = oldPrices.get(s.getSymbol());
                    if (oldPxVal == null) continue;
                    double oldPx = oldPxVal;
                    double newPx = s.getCurrentPrice();
                    double pctMoved = ((newPx - oldPx) / oldPx) * 100.0;
                    if (Math.abs(pctMoved) >= 1.7) { // Notable move >= 1.7%
                        String direction = pctMoved > 0 ? "SURGES ↗" : "PLUMMETS ↘";
                        Color toastColor = pctMoved > 0 ? greenAccent : redAccent;
                        toast.show(s.getSymbol() + " " + direction,
                                String.format("Price is now %s (%+.2f%%)", df.format(newPx), pctMoved),
                                toastColor);
                    }
                }
                
                // Auto-refresh selected stock panel details
                int selected = marketTable.getSelectedRow();
                if (selected >= 0) {
                    String sym = (String) marketModel.getValueAt(selected, 0);
                    Stock s = market.getStock(sym);
                    if (s != null) {
                        lblDetailName.setText(s.getName() + " (" + s.getSymbol() + ")");
                        double change = s.getPriceChangePercent() / 100.0;
                        String sign = s.getPriceChangePercent() >= 0 ? "+" : "";
                        lblDetailSymbolPrice.setText(df.format(s.getCurrentPrice()) + " (" + sign + pct.format(change) + ")");
                        lblDetailSymbolPrice.setForeground(s.getPriceChangePercent() >= 0 ? greenAccent : redAccent);
                        chartPanel.setData(s.getPriceHistory());
                    }
                }
            }
        });
        marketTimer.start();
        
        // Link MANUAL Simulation trigger button
        btnManualSim.addActionListener(e -> {
            market.fluctuatePrices();
            uiUpdater.refreshMarketView();
            uiUpdater.refreshPortfolioView();
            toast.show("Market Tick", "Manual price simulation step triggered.", blueAccent);
            
            // Refresh detailed selected pane
            int selected = marketTable.getSelectedRow();
            if (selected >= 0) {
                String sym = (String) marketModel.getValueAt(selected, 0);
                Stock s = market.getStock(sym);
                if (s != null) {
                    chartPanel.setData(s.getPriceHistory());
                }
            }
        });
        
        // Launch Frame
        frame.setVisible(true);
    }
    
    // Custom Panels Drawing Implementation Helpers
    private static class RoundPanel extends JPanel {
        private final int radius;
        private final Color bgColor;
        private final Color borderColor;
        
        public RoundPanel(int radius, Color bgColor, Color borderColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
            setOpaque(false);
        }
        
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bgColor);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.setColor(borderColor);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
        }
    }
    
    private static class FlatButton extends JButton {
        private final Color hoverColor;
        private final Color normalColor;
        private final int radius = 8;
        
        public FlatButton(String text, Color normalColor, Color hoverColor, Color textColor) {
            super(text);
            this.normalColor = normalColor;
            this.hoverColor = hoverColor;
            setForeground(textColor);
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setFont(new Font("Segoe UI", Font.BOLD, 12));
            setCursor(new Cursor(Cursor.HAND_CURSOR));
            
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setBackground(hoverColor);
                }
                @Override
                public void mouseExited(MouseEvent e) {
                    setBackground(normalColor);
                }
            });
            setBackground(normalColor);
        }
        
        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getBackground());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            super.paintComponent(g);
        }
    }
    
    private static class SparklinePanel extends JPanel {
        private List<Double> data;
        
        public SparklinePanel(List<Double> data) {
            this.data = data;
            setOpaque(false);
        }
        
        public void setData(List<Double> data) {
            this.data = data;
            repaint();
        }
        
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (data == null || data.size() < 2) return;
            
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            
            int w = getWidth();
            int h = getHeight();
            double min = Double.MAX_VALUE;
            double max = Double.MIN_VALUE;
            
            for (double val : data) {
                if (val < min) min = val;
                if (val > max) max = val;
            }
            
            if (max == min) {
                max += 1.0;
                min -= 1.0;
            }
            
            double range = max - min;
            int size = data.size();
            int[] xPoints = new int[size];
            int[] yPoints = new int[size];
            
            int paddingX = 15;
            int paddingY = 20;
            
            for (int i = 0; i < size; i++) {
                xPoints[i] = paddingX + (i * (w - 2 * paddingX) / (size - 1));
                yPoints[i] = h - paddingY - (int) (((data.get(i) - min) / range) * (h - 2 * paddingY));
            }
            
            // Bullish green vs Bearish red depending on first/last elements trend
            boolean bullish = data.get(size - 1) >= data.get(0);
            Color lineColor = bullish ? new Color(16, 185, 129) : new Color(239, 68, 68);
            Color fillGradColor = bullish ? new Color(16, 185, 129, 25) : new Color(239, 68, 68, 25);
            
            // 1. Draw gradient fill area under the line curve
            Path2D.Double path = new Path2D.Double();
            path.moveTo(xPoints[0], h - paddingY);
            for (int i = 0; i < size; i++) {
                path.lineTo(xPoints[i], yPoints[i]);
            }
            path.lineTo(xPoints[size - 1], h - paddingY);
            path.closePath();
            
            g2.setColor(fillGradColor);
            g2.fill(path);
            
            // 2. Draw historical trend line
            g2.setColor(lineColor);
            g2.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < size - 1; i++) {
                g2.drawLine(xPoints[i], yPoints[i], xPoints[i+1], yPoints[i+1]);
            }
            
            // 3. Highlight current (last) price point
            g2.setColor(lineColor);
            g2.fillOval(xPoints[size - 1] - 4, yPoints[size - 1] - 4, 8, 8);
            g2.setColor(Color.WHITE);
            g2.drawOval(xPoints[size - 1] - 4, yPoints[size - 1] - 4, 8, 8);
        }
    }
}
