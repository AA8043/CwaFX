package org.a8043.cwaFX.internal;

import cn.hutool.core.annotation.Alias;
import cn.hutool.core.annotation.PropIgnore;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.convert.ConverterRegistry;
import cn.hutool.core.lang.ParameterizedTypeImpl;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.ClassUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.TypeUtil;
import cn.hutool.json.*;
import cn.hutool.json.serialize.GlobalSerializeMapping;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.settings.Ignore;

import java.beans.Transient;
import java.io.File;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.function.Function;

/**
 * Internal field mapping shared by startup configuration and automatic settings.
 */
public final class ConfigurationFieldInjector {
    private ConfigurationFieldInjector() {
    }

    public static void injectAppConfig(JSONObject json, Object target, Map<Type, Function<Object, ?>> converters) {
        try {
            inject(json, target, target.getClass(), true, converters);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Unable to inject app.json fields", failure);
        }
    }

    public static Set<Field> injectSettings(JSONObject json, Object draft) throws ReflectiveOperationException {
        return inject(json, draft, draft.getClass(), false, Map.of());
    }

    private static Set<Field> inject(JSONObject json, Object target, Type type, boolean appConfig,
                                     Map<Type, Function<Object, ?>> converters) throws ReflectiveOperationException {
        Class<?> rawType = target.getClass();
        Map<String, Field> fields = fieldsByKey(rawType);
        Map<TypeVariable<?>, Type> bindings = typeBindings(type);
        List<Method> accessors = appConfig ? List.of() : accessorMethods(rawType);
        Set<Field> changed = new LinkedHashSet<>();
        for (var entry : json.entrySet()) {
            Field field = matchField(fields, entry.getKey());
            if (field == null || isExcluded(field) || Modifier.isFinal(field.getModifiers())) continue;

            Type valueType = resolveType(bindings, field.getGenericType());
            Class<?> valueClass = rawClass(valueType);
            Method setter = findSetter(accessors, field, valueClass);
            if (isExcluded(setter) || (!appConfig && setter == null && !Modifier.isPublic(field.getModifiers())))
                continue;

            if (setter != null && Modifier.isAbstract(valueClass.getModifiers())
                && !Modifier.isAbstract(setter.getParameterTypes()[0].getModifiers())
                && valueClass.isAssignableFrom(setter.getParameterTypes()[0])) {
                valueType = resolveType(bindings, setter.getGenericParameterTypes()[0]);
            }
            Object value = appConfig ? convertAppValue(valueType, entry.getValue(), converters)
                : convertValue(valueType, entry.getValue(), converters);
            if (appConfig && value == null) continue;

            field.setAccessible(true);
            if (setter == null) {
                field.set(target, value == null ? ClassUtil.getDefaultValue(field.getType()) : value);
            } else {
                setter.setAccessible(true);
                setter.invoke(target, value);
            }
            changed.add(field);
        }
        return changed;
    }

    private static Field matchField(Map<String, Field> fields, String name) {
        Field field = fields.get(name);
        return field == null ? fields.get(StrUtil.toCamelCase(name)) : field;
    }

    private static Map<TypeVariable<?>, Type> typeBindings(Type type) {
        Map<TypeVariable<?>, Type> bindings = new LinkedHashMap<>();
        bindTypes(type, bindings);
        return bindings;
    }

    private static void bindTypes(Type type, Map<TypeVariable<?>, Type> bindings) {
        Class<?> rawType = TypeUtil.getClass(type);
        if (rawType == null || rawType == Object.class) return;
        if (type instanceof ParameterizedType parameterized) {
            TypeVariable<?>[] variables = rawType.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int index = 0; index < variables.length; index++) {
                bindings.putIfAbsent(variables[index], resolveType(bindings, arguments[index]));
            }
        }
        bindTypes(rawType.getGenericSuperclass(), bindings);
        for (Type parent : rawType.getGenericInterfaces()) bindTypes(parent, bindings);
    }

    private static Type resolveType(Map<TypeVariable<?>, Type> bindings, Type type) {
        if (type instanceof TypeVariable<?> variable) {
            Type resolved = bindings.get(variable);
            return resolved == null ? rawClass(variable) : resolved;
        }
        if (type instanceof ParameterizedType parameterized) {
            Type[] arguments = parameterized.getActualTypeArguments();
            Type[] resolved = Arrays.stream(arguments).map(argument -> resolveType(bindings, argument)).toArray(Type[]::new);
            if (!Arrays.equals(arguments, resolved)) {
                return new ParameterizedTypeImpl(resolved, parameterized.getOwnerType(), parameterized.getRawType());
            }
        }
        if (type instanceof GenericArrayType array) {
            Type element = resolveType(bindings, array.getGenericComponentType());
            if (element instanceof Class<?> clazz) return clazz.arrayType();
            return (GenericArrayType) () -> element;
        }
        if (type instanceof WildcardType wildcard) return resolveType(bindings, wildcard.getUpperBounds()[0]);
        return type;
    }

    private static Object convertAppValue(Type type, Object raw, Map<Type, Function<Object, ?>> converters) {
        if (type instanceof Class<?> primitive && primitive.isPrimitive()) {
            type = MethodType.methodType(primitive).wrap().returnType();
        }
        try {
            return convertValue(type, raw, converters);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            return null;
        } catch (ReflectiveOperationException | RuntimeException invalidValue) {
            return null;
        }
    }

    private static Object convertValue(Type type, Object raw, Map<Type, Function<Object, ?>> converters)
        throws ReflectiveOperationException {
        if (JSONUtil.isNull(raw)) return null;
        Function<Object, ?> converter = converters.get(type);
        if (converter != null) return converter.apply(raw);
        if (type == File.class) return toFile(raw);

        Class<?> rawType = TypeUtil.getClass(type);
        if (raw instanceof JSON json && (GlobalSerializeMapping.getDeserializer(type) != null
                                         || (rawType != null && JSONBeanParser.class.isAssignableFrom(rawType)))) {
            return json.toBean(type);
        }
        if (ConverterRegistry.getInstance().getCustomConverter(type) != null) return Convert.convert(type, raw);

        Type element = arrayElement(type);
        if (raw instanceof JSONArray array && element != null) return convertArray(array, element, converters);
        if (rawType != null && raw instanceof JSONArray array && Collection.class.isAssignableFrom(rawType)) {
            return convertCollection(array, rawType, typeArguments(type, Collection.class)[0], converters);
        }
        if (rawType != null && raw instanceof JSONObject object) {
            if (Map.class.isAssignableFrom(rawType) && rawType != JSONObject.class) {
                return convertMap(object, rawType, typeArguments(type, Map.class), converters);
            }
            if (rawType.isRecord()) return convertRecord(object, rawType, type, converters);
            if (isBeanType(rawType)) {
                Constructor<?> constructor = rawType.getDeclaredConstructor();
                constructor.setAccessible(true);
                Object bean = constructor.newInstance();
                inject(object, bean, type, false, converters);
                return bean;
            }
        }
        return raw instanceof JSON json ? json.toBean(type) : Convert.convert(type, raw);
    }

    private static File toFile(Object value) {
        if (!(value instanceof String path) || path.isBlank()) {
            throw new IllegalArgumentException("Expected a non-blank file path");
        }
        if (path.equals("~")) return new File(System.getProperty("user.home"));
        if (path.startsWith("~/") || path.startsWith("~\\")) {
            return new File(System.getProperty("user.home"), path.substring(2));
        }
        return new File(path);
    }

    private static boolean isBeanType(Class<?> type) {
        return !type.isInterface() && !Modifier.isAbstract(type.getModifiers()) && !Enum.class.isAssignableFrom(type)
               && !ClassUtil.isJdkClass(type) && !JSON.class.isAssignableFrom(type) && !JSONString.class.isAssignableFrom(type)
               && !Number.class.isAssignableFrom(type) && !CharSequence.class.isAssignableFrom(type)
               && !Date.class.isAssignableFrom(type) && !Calendar.class.isAssignableFrom(type)
               && !TemporalAccessor.class.isAssignableFrom(type) && !Iterable.class.isAssignableFrom(type);
    }

    private static Object convertRecord(JSONObject json, Class<?> rawType, Type type, Map<Type, Function<Object, ?>> converters)
        throws ReflectiveOperationException {
        Map<String, Field> fields = fieldsByKey(rawType);
        Map<String, Object> values = new LinkedHashMap<>();
        for (var entry : json.entrySet()) {
            Field field = matchField(fields, entry.getKey());
            if (field != null && !isExcluded(field)) values.put(field.getName(), entry.getValue());
        }
        RecordComponent[] components = rawType.getRecordComponents();
        Map<TypeVariable<?>, Type> bindings = typeBindings(type);
        Class<?>[] parameters = new Class<?>[components.length];
        Object[] arguments = new Object[components.length];
        for (int index = 0; index < components.length; index++) {
            RecordComponent component = components[index];
            Class<?> parameter = component.getType();
            parameters[index] = parameter;
            Object value = convertValue(resolveType(bindings, component.getGenericType()), values.get(component.getName()),
                converters);
            arguments[index] = value == null ? ClassUtil.getDefaultValue(parameter) : value;
        }
        Constructor<?> constructor = rawType.getDeclaredConstructor(parameters);
        constructor.setAccessible(true);
        return constructor.newInstance(arguments);
    }

    private static Type arrayElement(Type type) {
        if (type instanceof GenericArrayType array) return array.getGenericComponentType();
        return type instanceof Class<?> clazz ? clazz.getComponentType() : null;
    }

    private static Class<?> rawClass(Type type) {
        Type element = arrayElement(type);
        if (element != null) return rawClass(element).arrayType();
        Class<?> clazz = TypeUtil.getClass(type);
        return clazz == null ? Object.class : clazz;
    }

    private static Object convertArray(JSONArray json, Type element, Map<Type, Function<Object, ?>> converters)
        throws ReflectiveOperationException {
        Class<?> component = rawClass(element);
        Object array = Array.newInstance(component, json.size());
        for (int index = 0; index < json.size(); index++) {
            Object value = convertValue(element, json.get(index), converters);
            Array.set(array, index, value == null ? ClassUtil.getDefaultValue(component) : value);
        }
        return array;
    }

    private static Type[] typeArguments(Type type, Class<?> container) {
        Map<TypeVariable<?>, Type> bindings = typeBindings(type);
        return Arrays.stream(container.getTypeParameters()).map(variable -> resolveType(bindings, variable)).toArray(Type[]::new);
    }

    @SuppressWarnings("unchecked")
    private static Collection<?> convertCollection(JSONArray json, Class<?> rawType, Type element,
                                                   Map<Type, Function<Object, ?>> converters)
        throws ReflectiveOperationException {
        Class<Object> elementClass = (Class<Object>) rawClass(element);
        Collection<Object> values = rawType == Set.class ? new LinkedHashSet<>() : CollUtil.create(rawType, elementClass);
        for (Object raw : json) values.add(convertValue(element, raw, converters));
        return values;
    }

    private static Map<?, ?> convertMap(JSONObject json, Class<?> rawType, Type[] arguments,
                                        Map<Type, Function<Object, ?>> converters) throws ReflectiveOperationException {
        Map<Object, Object> values;
        if (rawType.isAssignableFrom(LinkedHashMap.class)) values = new LinkedHashMap<>();
        else if (rawType == SortedMap.class || rawType == NavigableMap.class) values = new TreeMap<>();
        else values = MapUtil.createMap(rawType);
        for (var entry : json.entrySet()) {
            Object key = convertValue(arguments[0], entry.getKey(), converters);
            values.put(key, convertValue(arguments[1], entry.getValue(), converters));
        }
        return values;
    }

    public static JSONObject serializeSettings(Object bean) {
        Class<?> type = bean.getClass();
        List<Method> accessors = accessorMethods(type);
        JSONObject json = new JSONObject();
        for (var entry : fieldsByKey(type).entrySet()) {
            Field field = entry.getValue();
            if (isExcluded(field)) continue;

            Method getter = findGetter(accessors, field);
            if (isExcluded(getter) || (getter == null && !Modifier.isPublic(field.getModifiers()))) continue;
            try {
                Object value;
                if (getter == null) {
                    field.setAccessible(true);
                    value = field.get(bean);
                } else {
                    getter.setAccessible(true);
                    value = getter.invoke(bean);
                }
                json.set(entry.getKey(), serializeValue(value));
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unable to read settings field " + field, exception);
            }
        }
        return json;
    }

    private static Object serializeValue(Object value) {
        if (value == null || value instanceof JSON || value instanceof JSONString) return value;
        Class<?> type = value.getClass();
        if (GlobalSerializeMapping.getSerializer(type) != null) return value;
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> result.put(key, serializeValue(item)));
            return result;
        }
        if (value instanceof Iterable<?> items) {
            List<Object> result = new ArrayList<>();
            for (Object item : items) result.add(serializeValue(item));
            return result;
        }
        if (value instanceof Object[] items) {
            return Arrays.stream(items).map(ConfigurationFieldInjector::serializeValue).toList();
        }
        return isBeanType(type) ? serializeSettings(value) : value;
    }

    private static Map<String, Field> fieldsByKey(Class<?> type) {
        Map<String, Field> fieldsByName = new LinkedHashMap<>();
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!field.isSynthetic()) fieldsByName.putIfAbsent(field.getName(), field);
            }
        }
        Map<String, Field> fieldsByKey = new LinkedHashMap<>();
        for (Field field : fieldsByName.values()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            Alias alias = field.getAnnotation(Alias.class);
            fieldsByKey.putIfAbsent(alias == null ? field.getName() : alias.value(), field);
        }
        return fieldsByKey;
    }

    private static boolean isExcluded(Field field) {
        return Modifier.isTransient(field.getModifiers()) || field.isAnnotationPresent(Autowired.class)
               || field.isAnnotationPresent(Ignore.class) || field.isAnnotationPresent(PropIgnore.class);
    }

    private static boolean isExcluded(Method method) {
        return method != null && (method.isAnnotationPresent(Transient.class) || method.isAnnotationPresent(Ignore.class)
                                  || method.isAnnotationPresent(PropIgnore.class));
    }

    private static Method findGetter(List<Method> accessors, Field field) {
        List<Method> methods = accessors.stream()
            .filter(method -> canAccessField(method, field))
            .filter(method -> method.getParameterCount() == 0 && method.getReturnType() != void.class)
            .toList();
        String name = field.getName();
        String suffix = StrUtil.upperFirst(name);
        if (field.getDeclaringClass().isRecord()) return findNamed(methods, name);
        if (isBoolean(field)) {
            return findNamed(methods, "is" + booleanSuffix(field, suffix), "get" + suffix, "is" + suffix);
        }
        return findNamed(methods, "get" + suffix);
    }

    private static Method findSetter(List<Method> accessors, Field field, Class<?> valueType) {
        Class<?> fieldType = field.getType();
        List<Method> methods = accessors.stream()
            .filter(method -> canAccessField(method, field))
            .filter(method -> method.getParameterCount() == 1)
            .filter(method -> {
                Class<?> parameter = method.getParameterTypes()[0];
                return fieldType.isAssignableFrom(parameter)
                       && (parameter.isAssignableFrom(valueType) || valueType.isAssignableFrom(parameter));
            })
            .sorted(Comparator.comparing(method -> method.getParameterTypes()[0] != fieldType))
            .toList();
        String suffix = StrUtil.upperFirst(field.getName());
        return findNamed(methods, "set" + booleanSuffix(field, suffix), "set" + suffix);
    }

    private static boolean isBoolean(Field field) {
        return field.getType() == boolean.class || field.getType() == Boolean.class;
    }

    private static String booleanSuffix(Field field, String suffix) {
        String name = field.getName();
        return isBoolean(field) && name.startsWith("is") && name.length() > 2 ? name.substring(2) : suffix;
    }

    private static List<Method> accessorMethods(Class<?> type) {
        List<Method> methods = new ArrayList<>();
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            methods.addAll(Arrays.asList(current.getDeclaredMethods()));
        }
        Arrays.stream(type.getMethods()).filter(Method::isDefault).forEach(methods::add);
        return methods.stream().filter(method -> !Modifier.isStatic(method.getModifiers()) && !method.isSynthetic()).toList();
    }

    private static boolean canAccessField(Method method, Field field) {
        // A superclass accessor above the field's declaration could access a shadowed field.
        Class<?> owner = method.getDeclaringClass();
        return owner.isInterface() || field.getDeclaringClass().isAssignableFrom(owner);
    }

    private static Method findNamed(List<Method> methods, String... names) {
        for (String name : names) {
            for (Method method : methods) {
                if (method.getName().equals(name)) return method;
            }
        }
        for (String name : names) {
            for (Method method : methods) {
                if (method.getName().equalsIgnoreCase(name)) return method;
            }
        }
        return null;
    }
}
