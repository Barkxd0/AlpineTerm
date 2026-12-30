package dev.aiwolfie.alpineterm;

public class ModelDiscoveryTest {
    public static void main(String[] args) {
        int total=0;
        for(int i=0;i<6;i++){
            int delay=ModelDiscovery.retryDelay(i,false,false);
            assert delay>0;
            total+=delay;
            assert ModelDiscovery.retryDelay(i,true,false)==delay;
            assert ModelDiscovery.retryDelay(i,false,true)==delay;
            assert ModelDiscovery.retryDelay(i,true,true)==-1;
        }
        assert total>=30000 && total<60000;
        assert ModelDiscovery.retryDelay(6,false,false)==-1;
        assert ModelDiscovery.label("","provider/name").equals("name");
        assert ModelDiscovery.label("null","name").equals("name");
        assert ModelDiscovery.label("Big Pickle","big-pickle").equals("Big Pickle");
        System.out.println("Delayed model list, delayed default, bounded retries and model names passed");
    }
}
