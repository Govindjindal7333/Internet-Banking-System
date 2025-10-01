
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class InternetBankingSystem {

    public static void main(String[] args) {
        Bank bank = Bank.loadFromFile("bank.dat");
        if (bank == null) bank = new Bank();

        ConsoleUI ui = new ConsoleUI(bank);
        ui.start();

        bank.saveToFile("bank.dat");
        System.out.println("Bank data saved. Goodbye!");
    }

    // ---------- Console UI ----------
    static class ConsoleUI {
        private final Bank bank;
        private final Scanner sc = new Scanner(System.in);

        ConsoleUI(Bank bank) {
            this.bank = bank;
        }

        void start() {
            System.out.println("=== Welcome to Internet Banking System (with OTP) ===");
            boolean exit = false;
            while (!exit) {
                System.out.println();
                System.out.println("Main menu");
                System.out.println("1. Register (Open account)");
                System.out.println("2. Login");
                System.out.println("3. Exit");
                System.out.print("Choose: ");
                String choice = sc.nextLine().trim();
                switch (choice) {
                    case "1" -> register();
                    case "2" -> login();
                    case "3" -> exit = true;
                    default -> System.out.println("Invalid option.");
                }
            }
        }

        private void register() {
            System.out.println("--- Register New Account ---");
            System.out.print("Full name: ");
            String name = sc.nextLine().trim();
            if (name.isEmpty()) {
                System.out.println("Name cannot be empty.");
                return;
            }
            System.out.print("Mobile number (10 digits): ");
            String mobile = sc.nextLine().trim();
            if (!mobile.matches("\\d{10}")) {
                System.out.println("Invalid mobile number.");
                return;
            }
            double initBalance = readPositiveDouble("Initial deposit (min 0): ");
            String pin = readPin("Set 4-6 digit PIN: ");
            Account acc = bank.createAccount(name, mobile, initBalance, pin);
            System.out.println("Account created! Your account number: " + acc.getAccountNumber());
        }

        private void login() {
            System.out.println("--- Login ---");
            long accNum = readLong("Account number: ");
            Account acc = bank.getAccount(accNum);
            if (acc == null) {
                System.out.println("Account not found.");
                return;
            }
            String pin = readPin("Enter PIN: ");
            if (!acc.verifyPin(pin)) {
                System.out.println("Invalid PIN.");
                return;
            }

            // Generate and “send” OTP
            String otp = bank.generateOTP(acc.getAccountNumber());
            System.out.printf("OTP has been sent to your registered mobile (%s)%n", acc.getMobileMasked());
            System.out.printf("[DEBUG: OTP is %s]%n", otp); // show OTP for testing

            System.out.print("Enter OTP: ");
            String entered = sc.nextLine().trim();
            if (!bank.verifyOTP(acc.getAccountNumber(), entered)) {
                System.out.println("Invalid OTP. Login failed.");
                return;
            }

            System.out.printf("Welcome, %s!%n", acc.getName());
            accountMenu(acc);
        }

        private void accountMenu(Account acc) {
            boolean logout = false;
            while (!logout) {
                System.out.println();
                System.out.println("Account Menu");
                System.out.println("1. View balance");
                System.out.println("2. Deposit");
                System.out.println("3. Withdraw");
                System.out.println("4. Transfer");
                System.out.println("5. Mini statement");
                System.out.println("6. Change PIN");
                System.out.println("7. Logout");
                System.out.print("Choose: ");
                String c = sc.nextLine().trim();
                switch (c) {
                    case "1" -> System.out.printf("Balance: ₹%.2f%n", acc.getBalance());
                    case "2" -> {
                        double amt = readPositiveDouble("Deposit amount: ");
                        bank.deposit(acc.getAccountNumber(), amt);
                        System.out.println("Deposit successful.");
                    }
                    case "3" -> {
                        double amt = readPositiveDouble("Withdraw amount: ");
                        boolean ok = bank.withdraw(acc.getAccountNumber(), amt);
                        if (ok) System.out.println("Withdrawal successful.");
                        else System.out.println("Insufficient funds.");
                    }
                    case "4" -> {
                        long toAcc = readLong("Recipient account number: ");
                        double amt = readPositiveDouble("Amount to transfer: ");
                        boolean ok = bank.transfer(acc.getAccountNumber(), toAcc, amt);
                        if (ok) System.out.println("Transfer successful.");
                        else System.out.println("Transfer failed.");
                    }
                    case "5" -> {
                        List<Transaction> txs = acc.getTransactions();
                        if (txs.isEmpty()) System.out.println("No transactions yet.");
                        else {
                            System.out.println("Last transactions:");
                            int count = 0;
                            for (int i = txs.size()-1; i >= 0 && count < 10; i--, count++) {
                                System.out.println(txs.get(i));
                            }
                        }
                    }
                    case "6" -> {
                        String newPin = readPin("Enter new PIN: ");
                        acc.setPinHashed(Utils.hashPin(newPin));
                        System.out.println("PIN changed successfully.");
                    }
                    case "7" -> logout = true;
                    default -> System.out.println("Invalid option.");
                }
            }
        }

        private double readPositiveDouble(String prompt) {
            while (true) {
                System.out.print(prompt);
                try {
                    double v = Double.parseDouble(sc.nextLine().trim());
                    if (v < 0) { System.out.println("Amount must be non-negative."); continue; }
                    return v;
                } catch (NumberFormatException e) {
                    System.out.println("Enter a valid number.");
                }
            }
        }

        private long readLong(String prompt) {
            while (true) {
                System.out.print(prompt);
                try {
                    return Long.parseLong(sc.nextLine().trim());
                } catch (NumberFormatException e) {
                    System.out.println("Enter a valid integer.");
                }
            }
        }

        private String readPin(String prompt) {
            while (true) {
                System.out.print(prompt);
                String pin = sc.nextLine().trim();
                if (pin.matches("\\d{4,6}")) return pin;
                System.out.println("PIN must be 4 to 6 digits.");
            }
        }
    }

    // ---------- Bank ----------
    static class Bank implements Serializable {
        private static final long serialVersionUID = 1L;
        private final Map<Long, Account> accounts = new HashMap<>();
        private final Map<Long, String> otpMap = new HashMap<>();
        private long nextAccountNumber = 1001001L;

        public Account createAccount(String name, String mobile, double initialDeposit, String pinPlain) {
            long accNum = nextAccountNumber++;
            Account acc = new Account(accNum, name, mobile, Utils.hashPin(pinPlain), initialDeposit);
            accounts.put(accNum, acc);
            if (initialDeposit > 0) {
                acc.addTransaction(new Transaction(Transaction.Type.DEPOSIT, initialDeposit, "Initial deposit"));
            }
            return acc;
        }

        public Account getAccount(long accNum) { return accounts.get(accNum); }

        public boolean deposit(long toAccNum, double amount) {
            Account to = accounts.get(toAccNum);
            if (to == null) return false;
            to.deposit(amount);
            to.addTransaction(new Transaction(Transaction.Type.DEPOSIT, amount, "Deposit"));
            return true;
        }

        public boolean withdraw(long fromAccNum, double amount) {
            Account from = accounts.get(fromAccNum);
            if (from == null) return false;
            synchronized (from) {
                if (from.getBalance() < amount) return false;
                from.withdraw(amount);
                from.addTransaction(new Transaction(Transaction.Type.WITHDRAWAL, amount, "Withdrawal"));
                return true;
            }
        }

        public boolean transfer(long fromAccNum, long toAccNum, double amount) {
            Account from = accounts.get(fromAccNum);
            Account to = accounts.get(toAccNum);
            if (from == null || to == null) return false;
            Account a1 = fromAccNum < toAccNum ? from : to;
            Account a2 = fromAccNum < toAccNum ? to : from;
            synchronized (a1) {
                synchronized (a2) {
                    if (from.getBalance() < amount) return false;
                    from.withdraw(amount);
                    to.deposit(amount);
                    from.addTransaction(new Transaction(Transaction.Type.TRANSFER_OUT, amount, "Transfer to " + toAccNum));
                    to.addTransaction(new Transaction(Transaction.Type.TRANSFER_IN, amount, "Transfer from " + fromAccNum));
                    return true;
                }
            }
        }

        // OTP methods
        public String generateOTP(long accNum) {
            String otp = String.format("%06d", new Random().nextInt(1000000));
            otpMap.put(accNum, otp);
            return otp;
        }

        public boolean verifyOTP(long accNum, String entered) {
            String expected = otpMap.get(accNum);
            if (expected != null && expected.equals(entered)) {
                otpMap.remove(accNum);
                return true;
            }
            return false;
        }

        // Persistence
        public void saveToFile(String filename) {
            try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(filename))) {
                oos.writeObject(this);
            } catch (IOException e) {
                System.err.println("Error saving bank data: " + e.getMessage());
            }
        }

        public static Bank loadFromFile(String filename) {
            File f = new File(filename);
            if (!f.exists()) return null;
            try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(f))) {
                Object obj = ois.readObject();
                if (obj instanceof Bank) return (Bank) obj;
            } catch (IOException | ClassNotFoundException e) {
                System.err.println("Failed to load bank data: " + e.getMessage());
            }
            return null;
        }
    }

    // ---------- Account ----------
    static class Account implements Serializable {
        private static final long serialVersionUID = 1L;
        private final long accountNumber;
        private final String name;
        private final String mobile;
        private double balance;
        private String pinHashed;
        private final List<Transaction> transactions = new ArrayList<>();

        public Account(long accountNumber, String name, String mobile, String pinHashed, double initialBalance) {
            this.accountNumber = accountNumber;
            this.name = name;
            this.mobile = mobile;
            this.pinHashed = pinHashed;
            this.balance = initialBalance;
        }

        public long getAccountNumber() { return accountNumber; }
        public String getName() { return name; }
        public String getMobile() { return mobile; }
        public String getMobileMasked() { return "******" + mobile.substring(mobile.length()-4); }
        public double getBalance() { return balance; }
        public List<Transaction> getTransactions() { return Collections.unmodifiableList(transactions); }

        public boolean verifyPin(String pinPlain) {
            return Objects.equals(pinHashed, Utils.hashPin(pinPlain));
        }

        public void setPinHashed(String newHashed) { this.pinHashed = newHashed; }

        public void deposit(double amt) { balance += amt; }

        public void withdraw(double amt) { balance -= amt; }

        public void addTransaction(Transaction t) { transactions.add(t); }
    }

    // ---------- Transaction ----------
    static class Transaction implements Serializable {
        private static final long serialVersionUID = 1L;
        enum Type {DEPOSIT, WITHDRAWAL, TRANSFER_IN, TRANSFER_OUT}
        private final Type type;
        private final double amount;
        private final String note;
        private final LocalDateTime timestamp;

        Transaction(Type type, double amount, String note) {
            this.type = type;
            this.amount = amount;
            this.note = note;
            this.timestamp = LocalDateTime.now();
        }

        public String toString() {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            return String.format("%s | %-12s | ₹%.2f | %s", timestamp.format(f), type, amount, note);
        }
    }

    // ---------- Utilities ----------
    static class Utils {
        public static String hashPin(String pin) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] hash = md.digest(pin.getBytes());
                StringBuilder sb = new StringBuilder();
                for (byte b : hash) sb.append(String.format("%02x", b));
                return sb.toString();
            } catch (NoSuchAlgorithmException e) {
                throw new RuntimeException(e);
            }
        }
    }
}

