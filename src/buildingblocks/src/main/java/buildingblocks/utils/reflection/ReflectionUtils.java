package buildingblocks.utils.reflection;


import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

public final class ReflectionUtils {

  private ReflectionUtils() {
  }

  public static Class<?> findClassFromName(String className) {
    try {
      return Class.forName(className);
    } catch (ClassNotFoundException e) {
      throw new RuntimeException(e);
    }
  }

  public static <T> Class<T> getGenericTypeParameter(Class<?> clazz, Class<?> interfaceType) {
    try {
      // Get the generic interfaces of the class
      Type[] genericInterfaces = clazz.getGenericInterfaces();

      // Iterate through the generic interfaces to find the one with the generic type parameter
      for (Type type : genericInterfaces) {
        if (type instanceof ParameterizedType) {
          ParameterizedType parameterizedType = (ParameterizedType) type;

          // Check if the raw type matches the provided interface type
          if (parameterizedType.getRawType().equals(interfaceType)) {
            Type[] typeArguments = parameterizedType.getActualTypeArguments();

            // Return the first type argument (T)
            if (typeArguments.length > 0 && typeArguments[0] instanceof Class) {
              return (Class<T>) typeArguments[0];
            }
          }
        }
      }

      throw new IllegalArgumentException("Could not infer generic type parameter for " + clazz.getName());
    } catch (Exception ex) {
      throw new IllegalArgumentException("Failed to infer generic type parameter", ex);
    }
  }
}
