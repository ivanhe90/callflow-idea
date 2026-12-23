package demo;

// Static analysis example. The method bodies only illustrate call relationships.
public class CheckoutController {
    private final OrderService orders;

    public CheckoutController(OrderService orders) {
        this.orders = orders;
    }

    public void checkout(int orderId) {
        orders.submit(orderId);
    }
}

interface OrderService {
    void submit(int orderId);
}

class OrderServiceImpl implements OrderService {
    private final InventoryService inventory = new InventoryService();
    private final OrderRepository repository = new OrderRepository();
    private final Payment payment;

    OrderServiceImpl(Payment payment) {
        this.payment = payment;
    }

    @Override
    public void submit(int orderId) {
        if (!inventory.available(orderId)) return;
        inventory.reserve(orderId);
        payment.charge(orderId);
        repository.save(orderId);
        sendReceipt(orderId);
    }

    private void sendReceipt(int orderId) {}
}

class InventoryService {
    boolean available(int orderId) { return true; }
    void reserve(int orderId) {}
}

interface Payment {
    void charge(int orderId);
}

class CardPayment implements Payment {
    public void charge(int orderId) {}
}

class WalletPayment implements Payment {
    public void charge(int orderId) {}
}

class OrderRepository {
    void save(int orderId) {}
}
