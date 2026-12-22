import java.lang.reflect.Method;
import java.util.List;

/**
 * Solo para las pruebas (app_process, no va en la app): hace que la ventana libre de una app quede SIEMPRE encima, como en
 * Samsung. Un emulador normal la manda detrás al traer StradaOS al frente, y por eso no mostró el fallo del S23 Ultra.
 */
public class Encima {
    public static void main(String[] a) throws Exception {
        Class<?> atm = Class.forName("android.app.ActivityTaskManager"), wct = Class.forName("android.window.WindowContainerTransaction"),
            org = Class.forName("android.window.WindowOrganizer"), tok = Class.forName("android.window.WindowContainerToken");
        Object m = atm.getMethod("getInstance").invoke(null);
        Method tasks = atm.getMethod("getTasks", int.class);
        Method top = null;
        try { top = wct.getMethod("setAlwaysOnTop", tok, boolean.class); } catch (NoSuchMethodException e) { }
        Method up = wct.getMethod("reorder", tok, boolean.class);
        System.out.println("encima: " + (top != null ? "setAlwaysOnTop" : "reorder"));
        int was = -1;
        while (true) {
            try {
                List<?> l = (List<?>) tasks.invoke(m, 20);
                for (int i = 0; i < l.size(); i++) {
                    Object t = l.get(i);
                    Object c = t.getClass().getField("baseActivity").get(t);
                    if (c == null || !c.toString().contains(a[0])) continue;
                    int mode = (Integer) t.getClass().getMethod("getWindowingMode").invoke(t);
                    if (mode != was) { System.out.println("encima: modo " + mode); }
                    if (mode == 5 && (top != null ? mode != was : i > 0)) {
                        Object w = wct.getConstructor().newInstance();
                        Object k = t.getClass().getField("token").get(t);
                        if (top != null) top.invoke(w, k, true);
                        up.invoke(w, k, true);
                        org.getMethod("applyTransaction", wct).invoke(org.getConstructor().newInstance(), w);
                    }
                    was = mode;
                }
            } catch (Throwable e) { System.out.println("encima: " + e + " " + e.getCause()); Thread.sleep(2000); }
            Thread.sleep(120);
        }
    }
}
