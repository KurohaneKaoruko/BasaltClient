package mc.basalt.client.event;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.ai.AILocalControl;
import mc.basalt.client.system.modules.ai.AIPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class EventBus {
    private static final Logger LOG = LoggerFactory.getLogger(EventBus.class);
    private static final Map<Class<? extends Event>, List<Listener>> listeners = new ConcurrentHashMap<>();

    public static synchronized void subscribe(Object object) {
        for (Method method : object.getClass().getDeclaredMethods()) {
            if (method.isAnnotationPresent(EventHandler.class)) {
                if (method.getParameterCount() != 1) continue;
                
                Class<?> eventType = method.getParameterTypes()[0];
                if (Event.class.isAssignableFrom(eventType)) {
                    @SuppressWarnings("unchecked")
                    Class<? extends Event> eventClass = (Class<? extends Event>) eventType;
                    
                    List<Listener> eventListeners = listeners.computeIfAbsent(eventClass, key -> new CopyOnWriteArrayList<>());
                    if (eventListeners.stream().anyMatch(listener -> listener.object == object && listener.method.equals(method))) {
                        continue;
                    }
                    method.setAccessible(true);
                    EventHandler annotation = method.getAnnotation(EventHandler.class);
                    eventListeners.add(new Listener(object, method, annotation.priority()));
                    eventListeners.sort(Comparator.comparingInt(Listener::getPriority).reversed());
                }
            }
        }
    }

    public static synchronized void unsubscribe(Object object) {
        listeners.values().forEach(list -> list.removeIf(listener -> listener.object == object));
    }

    public static void post(Event event) {
        if (!SessionIsolation.allows(event)) return;
        List<Listener> eventListeners = listeners.get(event.getClass());
        if (eventListeners != null) {
            // Keep the UI and AI sessions responsive without running the host's gameplay automation.
            boolean manual = (event instanceof TickEvent.Pre || event instanceof TickEvent.Post) && AILocalControl.active();
            for (Listener listener : eventListeners) {
                if (manual && listener.object instanceof Module module && module.getCategory() != Category.Render
                        && !(module instanceof AIPlayer) && !(module instanceof AIControl)) continue;
                try {
                    listener.method.invoke(listener.object, event);
                } catch (Exception e) {
                    Throwable cause = e instanceof InvocationTargetException invocation ? invocation.getCause() : e;
                    LOG.error("Event handler {}.{} failed", listener.object.getClass().getName(), listener.method.getName(), cause);
                }
            }
        }
    }

    private static class Listener {
        final Object object;
        final Method method;
        final int priority;

        public Listener(Object object, Method method, int priority) {
            this.object = object;
            this.method = method;
            this.priority = priority;
        }

        public int getPriority() {
            return priority;
        }
    }
}
