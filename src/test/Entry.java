package demo;

interface Service { void run(); }
interface Router { void route(); }
class A implements Router { public void route() {} }
class B implements Router { public void route() {} }
class ServiceImpl implements Service {
    int value;
    private int getValue() { return value; }
    private int getTotal() { return compute(); }
    private int compute() { return 1; }
    private void check() {}
    public void run() { check(); getValue(); getTotal(); }
}
class Entry {
    Service service;
    Router router;
    private void toCommand() {}
    void receive() { toCommand(); service.run(); router.route(); }
    void recursion() { recursion(); }
    void lookup(int id) {}
    void lookup(String name) {}
}
