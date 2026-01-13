package org.dromara.ai.plugin;

import org.dromara.common.core.utils.StringUtils;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collection;
import java.util.Enumeration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * PluginManager 插件管理器
 * 负责插件的加载、卸载和管理
 *
 * @author zhanggaoxue
 * @since 2025-11-24  15:52:33
 */
@Component
public class PluginManager {

    private static final Logger log = LoggerFactory.getLogger(PluginManager.class);

    // 存储已加载的插件
    private final Map<String, AiPlugin> loadedPlugins = new ConcurrentHashMap<>();

    // 插件目录
    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private Flyway flyway;

    /**
     * 加载所有插件
     */
    public void loadPlugins() {
        log.info("开始加载插件...");

        String pluginDir = applicationContext.getEnvironment().getProperty("algorithm.plugin-dir");
        if (StringUtils.isBlank(pluginDir)) {
            log.warn("未配置插件目录，请检查配置文件");
        }

        File folder = new File(pluginDir);
        if (!folder.exists()) {
            folder.mkdirs();
            log.debug("插件目录不存在，已创建: {}", folder.getAbsolutePath());
            return;
        }

        File[] jars = folder.listFiles((dir, name) -> name.endsWith(".jar"));
        if (jars == null || jars.length == 0) {
            log.debug("未找到任何插件jar包");
            return;
        }

        for (File jar : jars) {
            try {
                loadPluginFromJar(jar);
            } catch (Exception e) {
                log.error("加载插件失败: {}", jar.getName(), e);
            }
        }

        log.info("插件加载完成，共加载 {} 个插件", loadedPlugins.size());
    }

    /**
     * 从jar文件加载插件
     *
     * @param jarFile jar文件
     * @throws Exception 加载异常
     */
    private void loadPluginFromJar(File jarFile) throws Exception {
        log.debug("正在加载插件: {}", jarFile.getName());

        URL jarUrl = jarFile.toURI().toURL();
        URLClassLoader classLoader = new URLClassLoader(new URL[]{jarUrl},
            this.getClass().getClassLoader());

        try (JarFile jar = new JarFile(jarFile)) {
            Enumeration<JarEntry> entries = jar.entries();
            boolean hasDbMigration = false;

            // 检查是否有数据库迁移脚本
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.getName().startsWith("db/migration/") &&
                    entry.getName().endsWith(".sql")) {
                    hasDbMigration = true;
                    break;
                }
            }

            // 创建独立的Spring应用上下文用于加载插件
            AnnotationConfigApplicationContext pluginContext = new AnnotationConfigApplicationContext();
            pluginContext.setParent(applicationContext);
            pluginContext.setClassLoader(classLoader);

            // 扫描并注册所有Spring组件
            scanAndRegisterComponents(jar, classLoader, pluginContext);

            // 刷新上下文以注册所有Bean
            if (pluginContext.getBeanDefinitionCount() > 0) {
                pluginContext.refresh();
            }

            // 查找并注册插件
            findAndRegisterPlugins(jar, classLoader, pluginContext);

            // 如果插件包含数据库迁移脚本，则执行Flyway迁移
            if (hasDbMigration) {
                log.debug("检测到插件 {} 包含数据库迁移脚本，正在执行迁移...", jarFile.getName());
                executePluginMigration(jarFile);
            }
        }
    }

    /**
     * 扫描并注册所有Spring组件
     *
     * @param jar jar文件
     * @param classLoader 类加载器
     * @param pluginContext 插件上下文
     * @throws Exception 异常
     */
    private void scanAndRegisterComponents(JarFile jar, URLClassLoader classLoader, AnnotationConfigApplicationContext pluginContext) throws Exception {
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.getName().endsWith(".class")) {
                String className = entry.getName()
                    .replace("/", ".")
                    .replace(".class", "");

                try {
                    Class<?> clazz = classLoader.loadClass(className);

                    // 注册插件中的Spring组件
                    if (isSpringComponent(clazz)) {
                        pluginContext.register(clazz);
                        log.debug("注册Spring组件: {}", className);
                    }

                    // 特别处理Mapper配置类
                    if (className.endsWith("MapperConfig") && clazz.isAnnotationPresent(org.springframework.context.annotation.Configuration.class)) {
                        pluginContext.register(clazz);
                        log.debug("注册Mapper配置类: {}", className);
                    }
                } catch (Exception e) {
                    log.warn("无法加载类: {}", className, e);
                }
            }
        }
    }

    /**
     * 查找并注册插件
     *
     * @param jar jar文件
     * @param classLoader 类加载器
     * @param pluginContext 插件上下文
     * @throws Exception 异常
     */
    private void findAndRegisterPlugins(JarFile jar, URLClassLoader classLoader, AnnotationConfigApplicationContext pluginContext) throws Exception {
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.getName().endsWith(".class")) {
                String className = entry.getName()
                    .replace("/", ".")
                    .replace(".class", "");

                try {
                    Class<?> clazz = classLoader.loadClass(className);

                    if (AiPlugin.class.isAssignableFrom(clazz) &&
                        !clazz.equals(AiPlugin.class)) {
                        AiPlugin plugin = (AiPlugin) pluginContext.getBean(clazz);
                        loadedPlugins.put(plugin.getName(), plugin);
                        log.info("成功加载插件: {} v{}", plugin.getName(), plugin.getVersion());

                        // 注册插件中的Controller到主应用的RequestMappingHandlerMapping
                        registerPluginControllers(pluginContext);
                    }
                } catch (Exception e) {
                    log.warn("无法加载插件类: {}", className, e);
                }
            }
        }
    }

    /**
     * 注册插件中的Controller到主应用的RequestMappingHandlerMapping
     *
     * @param pluginContext 插件上下文
     */
    private void registerPluginControllers(AnnotationConfigApplicationContext pluginContext) {
        try {
            // 通过指定bean名称获取RequestMappingHandlerMapping实例，避免NoUniqueBeanDefinitionException
            RequestMappingHandlerMapping requestMappingHandlerMapping = applicationContext.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);

            // 获取插件上下文中所有的Controller和RestController
            Map<String, Object> controllers = pluginContext.getBeansWithAnnotation(org.springframework.stereotype.Controller.class);
            controllers.putAll(pluginContext.getBeansWithAnnotation(org.springframework.web.bind.annotation.RestController.class));

            log.debug("找到 {} 个插件Controller准备注册", controllers.size());
            for (Map.Entry<String, Object> entry : controllers.entrySet()) {
                Object controller = entry.getValue();
                log.debug("正在注册插件Controller: {}", controller.getClass().getName());

                // 注册Controller到RequestMappingHandlerMapping
                Method[] methods = controller.getClass().getMethods(); // 改为getMethods而不是getDeclaredMethods
                int registeredMethods = 0;
                for (Method method : methods) {
                    if (registerHandlerMethod(requestMappingHandlerMapping, controller, method)) {
                        registeredMethods++;
                    }
                }
                log.debug("Controller {} 共注册了 {} 个方法", controller.getClass().getName(), registeredMethods);
            }
        } catch (Exception e) {
            log.warn("注册插件Controller失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 注册处理方法
     *
     * @param requestMappingHandlerMapping RequestMappingHandlerMapping实例
     * @param controller Controller实例
     * @param method 处理方法
     * @return 是否成功注册
     */
    private boolean registerHandlerMethod(RequestMappingHandlerMapping requestMappingHandlerMapping, Object controller, Method method) {
        try {
            if (method.isAnnotationPresent(org.springframework.web.bind.annotation.RequestMapping.class) ||
                method.isAnnotationPresent(org.springframework.web.bind.annotation.GetMapping.class) ||
                method.isAnnotationPresent(org.springframework.web.bind.annotation.PostMapping.class) ||
                method.isAnnotationPresent(org.springframework.web.bind.annotation.PutMapping.class) ||
                method.isAnnotationPresent(org.springframework.web.bind.annotation.DeleteMapping.class) ||
                method.isAnnotationPresent(org.springframework.web.bind.annotation.PatchMapping.class)) {

                // 获取类上的RequestMapping注解作为基础路径
                String basePath = "";
                Class<?> controllerClass = controller.getClass();
                if (controllerClass.isAnnotationPresent(org.springframework.web.bind.annotation.RequestMapping.class)) {
                    org.springframework.web.bind.annotation.RequestMapping classMapping =
                        controllerClass.getAnnotation(org.springframework.web.bind.annotation.RequestMapping.class);
                    if (classMapping.value().length > 0) {
                        basePath = classMapping.value()[0];
                    } else if (classMapping.path().length > 0) {
                        basePath = classMapping.path()[0];
                    }
                }

                // 构建RequestMappingInfo
                RequestMappingInfo.Builder builder = null;

                if (method.isAnnotationPresent(org.springframework.web.bind.annotation.RequestMapping.class)) {
                    org.springframework.web.bind.annotation.RequestMapping reqMap =
                        method.getAnnotation(org.springframework.web.bind.annotation.RequestMapping.class);
                    String[] methodPaths = reqMap.value().length > 0 ? reqMap.value() : reqMap.path();
                    String[] fullPaths = new String[methodPaths.length];
                    for (int i = 0; i < methodPaths.length; i++) {
                        fullPaths[i] = combinePath(basePath, methodPaths[i]);
                    }
                    builder = RequestMappingInfo.paths(fullPaths);
                } else if (method.isAnnotationPresent(org.springframework.web.bind.annotation.GetMapping.class)) {
                    org.springframework.web.bind.annotation.GetMapping reqMap =
                        method.getAnnotation(org.springframework.web.bind.annotation.GetMapping.class);
                    String[] methodPaths = reqMap.value().length > 0 ? reqMap.value() : reqMap.path();
                    String[] fullPaths = new String[methodPaths.length];
                    for (int i = 0; i < methodPaths.length; i++) {
                        fullPaths[i] = combinePath(basePath, methodPaths[i]);
                    }
                    builder = RequestMappingInfo.paths(fullPaths)
                        .methods(org.springframework.web.bind.annotation.RequestMethod.GET);
                } else if (method.isAnnotationPresent(org.springframework.web.bind.annotation.PostMapping.class)) {
                    org.springframework.web.bind.annotation.PostMapping reqMap =
                        method.getAnnotation(org.springframework.web.bind.annotation.PostMapping.class);
                    String[] methodPaths = reqMap.value().length > 0 ? reqMap.value() : reqMap.path();
                    String[] fullPaths = new String[methodPaths.length];
                    for (int i = 0; i < methodPaths.length; i++) {
                        fullPaths[i] = combinePath(basePath, methodPaths[i]);
                    }
                    builder = RequestMappingInfo.paths(fullPaths)
                        .methods(org.springframework.web.bind.annotation.RequestMethod.POST);
                } else if (method.isAnnotationPresent(org.springframework.web.bind.annotation.PutMapping.class)) {
                    org.springframework.web.bind.annotation.PutMapping reqMap =
                        method.getAnnotation(org.springframework.web.bind.annotation.PutMapping.class);
                    String[] methodPaths = reqMap.value().length > 0 ? reqMap.value() : reqMap.path();
                    String[] fullPaths = new String[methodPaths.length];
                    for (int i = 0; i < methodPaths.length; i++) {
                        fullPaths[i] = combinePath(basePath, methodPaths[i]);
                    }
                    builder = RequestMappingInfo.paths(fullPaths)
                        .methods(org.springframework.web.bind.annotation.RequestMethod.PUT);
                } else if (method.isAnnotationPresent(org.springframework.web.bind.annotation.DeleteMapping.class)) {
                    org.springframework.web.bind.annotation.DeleteMapping reqMap =
                        method.getAnnotation(org.springframework.web.bind.annotation.DeleteMapping.class);
                    String[] methodPaths = reqMap.value().length > 0 ? reqMap.value() : reqMap.path();
                    String[] fullPaths = new String[methodPaths.length];
                    for (int i = 0; i < methodPaths.length; i++) {
                        fullPaths[i] = combinePath(basePath, methodPaths[i]);
                    }
                    builder = RequestMappingInfo.paths(fullPaths)
                        .methods(org.springframework.web.bind.annotation.RequestMethod.DELETE);
                } else if (method.isAnnotationPresent(org.springframework.web.bind.annotation.PatchMapping.class)) {
                    org.springframework.web.bind.annotation.PatchMapping reqMap =
                        method.getAnnotation(org.springframework.web.bind.annotation.PatchMapping.class);
                    String[] methodPaths = reqMap.value().length > 0 ? reqMap.value() : reqMap.path();
                    String[] fullPaths = new String[methodPaths.length];
                    for (int i = 0; i < methodPaths.length; i++) {
                        fullPaths[i] = combinePath(basePath, methodPaths[i]);
                    }
                    builder = RequestMappingInfo.paths(fullPaths)
                        .methods(org.springframework.web.bind.annotation.RequestMethod.PATCH);
                }

                if (builder != null) {
                    RequestMappingInfo requestMappingInfo = builder.build();
                    // 使用反射调用protected方法
                    Method registerMethod = RequestMappingHandlerMapping.class.getDeclaredMethod(
                        "registerHandlerMethod", Object.class, Method.class, RequestMappingInfo.class);
                    registerMethod.setAccessible(true);
                    registerMethod.invoke(requestMappingHandlerMapping, controller, method, requestMappingInfo);
                    log.debug("注册插件Controller方法: {}.{}, 路径: {}", method.getDeclaringClass().getSimpleName(), method.getName(), requestMappingInfo);
                    return true;
                }
            }
        } catch (Exception e) {
            log.warn("注册插件Controller方法失败: {}", e.getMessage(), e);
        }
        return false;
    }

    /**
     * 合并基础路径和方法路径
     *
     * @param basePath 基础路径
     * @param methodPath 方法路径
     * @return 合并后的路径
     */
    private String combinePath(String basePath, String methodPath) {
        if (basePath.isEmpty()) {
            return methodPath;
        }

        // 确保基础路径不以/结尾
        if (basePath.endsWith("/")) {
            basePath = basePath.substring(0, basePath.length() - 1);
        }

        // 确保方法路径以/开头
        if (!methodPath.isEmpty() && !methodPath.startsWith("/")) {
            methodPath = "/" + methodPath;
        }

        return basePath + methodPath;
    }

    /**
     * 判断类是否为Spring组件
     *
     * @param clazz 类
     * @return 是否为Spring组件
     */
    private boolean isSpringComponent(Class<?> clazz) {
        if (clazz.isInterface()) {
            return false;
        }
        if (java.lang.reflect.Modifier.isAbstract(clazz.getModifiers())) {
            return false;
        }
        return clazz.isAnnotationPresent(org.springframework.stereotype.Component.class) ||
               clazz.isAnnotationPresent(org.apache.ibatis.annotations.Mapper.class) ||
               clazz.isAnnotationPresent(org.springframework.stereotype.Service.class) ||
               clazz.isAnnotationPresent(org.springframework.stereotype.Repository.class) ||
               clazz.isAnnotationPresent(org.springframework.stereotype.Controller.class) ||
               clazz.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class);
    }

    /**
     * 获取插件标识符
     *
     * @param jarFile jar文件
     * @return 插件标识符
     */
    private String getPluginIdentifier(File jarFile) {
        String fileName = jarFile.getName();
        // 移除.jar后缀
        if (fileName.endsWith(".jar")) {
            fileName = fileName.substring(0, fileName.length() - 4);
        }
        // 将文件名转换为合法的表名标识符（只保留字母、数字和下划线）
        return fileName.replaceAll("[^a-zA-Z0-9_]", "_").toLowerCase();
    }

    /**
     * 执行插件的数据库迁移
     *
     * @param jarFile 插件jar文件
     */
    private void executePluginMigration(File jarFile) {
        try {
            // 为插件创建临时目录来存放迁移脚本
            String tempDir = System.getProperty("java.io.tmpdir");
            File pluginMigrationDir = new File(tempDir, "plugin_migrations_" + System.currentTimeMillis());
            pluginMigrationDir.mkdirs();

            // 从jar包中提取迁移脚本到临时目录
            try (JarFile jar = new JarFile(jarFile)) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.getName().startsWith("db/migration/") &&
                        entry.getName().endsWith(".sql")) {
                        // 提取文件
                        File outputFile = new File(pluginMigrationDir,
                            entry.getName().substring("db/migration/".length()));
                        outputFile.getParentFile().mkdirs();

                        // 从jar中读取并写入到临时文件
                        try (InputStream is = jar.getInputStream(entry);
                             FileOutputStream fos = new FileOutputStream(outputFile)) {
                            byte[] buffer = new byte[1024];
                            int bytesRead;
                            while ((bytesRead = is.read(buffer)) != -1) {
                                fos.write(buffer, 0, bytesRead);
                            }
                        }
                    }
                }
            }

            // 检查是否有迁移文件
            if (pluginMigrationDir.listFiles() != null && pluginMigrationDir.listFiles().length > 0) {
                // 使用插件特定的配置执行Flyway迁移
                Flyway pluginFlyway = Flyway.configure()
                    .dataSource(flyway.getConfiguration().getDataSource())
                    .locations("filesystem:" + pluginMigrationDir.getAbsolutePath())
                    .table("flyway_schema_history_" + getPluginIdentifier(jarFile)) // 插件独立的历史表
                    .baselineOnMigrate(true) // 初始化基线
                    .load();

                // 执行迁移
                pluginFlyway.migrate();
                log.info("插件数据库迁移执行完成");
            } else {
                log.info("未找到插件数据库迁移脚本");
            }

            // 清理临时目录
            deleteRecursively(pluginMigrationDir);
        } catch (Exception e) {
            log.error("插件数据库迁移失败", e);
        }
    }

    /**
     * 递归删除目录
     *
     * @param file 要删除的文件或目录
     */
    private void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursively(child);
                }
            }
        }
        file.delete();
    }

    /**
     * 根据模型类型获取对应的插件
     *
     * @param pluginCode 插件代码
     * @return 对应的插件，如果找不到返回null
     */
    public AiPlugin getPluginByCode(String pluginCode) {
        for (AiPlugin plugin : loadedPlugins.values()) {
            if (plugin.getCode().equals(pluginCode)) {
                return plugin;
            }
        }
        return null;
    }

    /**
     * 获取所有已加载的插件
     *
     * @return 插件列表
     */
    public Collection<AiPlugin> getAllPlugins() {
        return loadedPlugins.values();
    }

    /**
     * 卸载插件
     *
     * @param pluginName 插件名称
     */
    public void unloadPlugin(String pluginName) {
        loadedPlugins.remove(pluginName);
        log.info("已卸载插件: {}", pluginName);
    }

    /**
     * 重新加载所有插件
     */
    public void reloadPlugins() {
        loadedPlugins.clear();
        loadPlugins();
    }
}
