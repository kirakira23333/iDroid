// SPDX-License-Identifier: GPL-3.0-or-later
// Vulkan entry point for iDroid's Turnip subprocess. Android's Vulkan loader
// supplies the Android surface and swapchain for Mesa's Android driver module.
#include <vulkan/vulkan.h>
#include <sys/system_properties.h>
#include <unistd.h>
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <string>

namespace {
[[noreturn]] void fail(const char* reason) {
    std::fprintf(stderr, "iDroid Turnip: %s\n", reason);
    std::exit(1);
}

PFN_vkGetInstanceProcAddr openTurnip() {
    const char* dir = std::getenv("IDROID_TURNIP_DIR");
    const char* libs = std::getenv("IDROID_TURNIP_LIBDIR");
    if (!dir || !libs) fail("missing driver directory");
    char model[PROP_VALUE_MAX] = {};
    if (!__system_property_get("ro.hardware.vulkan", model) &&
        !__system_property_get("ro.board.platform", model))
        fail("Android did not report a Vulkan module name");
    const auto module = std::string(dir) + "/vulkan." + model + ".so";
    const auto driver = std::string(libs) + "/libidroid_turnip.so";
    if (symlink(driver.c_str(), module.c_str()) && errno != EEXIST) fail(std::strerror(errno));

    void* vulkan = dlopen("/system/lib64/libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!vulkan) fail(dlerror());
    // GraphicsEnv is the platform API used by Android's updatable GPU drivers.
    // Resolve it in the system loader's dependencies; OEM builds can omit it.
    using Instance = void* (*)();
    using SetPath = void (*)(void*, const std::string&, const std::string&);
    using DriverNamespace = void* (*)(void*);
    auto env = reinterpret_cast<Instance>(dlsym(vulkan, "_ZN7android11GraphicsEnv11getInstanceEv"));
    auto setPath = reinterpret_cast<SetPath>(dlsym(vulkan,
        "_ZN7android11GraphicsEnv30setDriverPathAndSphalLibrariesERKNSt3__112basic_stringIcNS1_11char_traitsIcEENS1_9allocatorIcEEEES9_"));
    auto driverNamespace = reinterpret_cast<DriverNamespace>(
        dlsym(vulkan, "_ZN7android11GraphicsEnv18getDriverNamespaceEv"));
    if (!env || !setPath || !driverNamespace) fail("Android's updatable driver API is unavailable");
    void* graphics = env();
    setPath(graphics, std::string(dir) + ":" + libs, {});
    if (!driverNamespace(graphics)) fail("Android could not open the driver directory");
    auto get = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(vulkan, "vkGetInstanceProcAddr"));
    if (!get) fail(dlerror());
    return get;
}

bool identify(PFN_vkGetInstanceProcAddr get, VkInstance instance) {
    auto devices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(get(instance, "vkEnumeratePhysicalDevices"));
    auto properties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(get(instance, "vkGetPhysicalDeviceProperties2"));
    VkPhysicalDevice gpu;
    uint32_t count = 1;
    if (!devices || !properties) fail("Vulkan device queries unavailable");
    VkResult result = devices(instance, &count, &gpu);
    if ((result != VK_SUCCESS && result != VK_INCOMPLETE) || !count) fail("no Vulkan device");
    VkPhysicalDeviceDriverProperties driver{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES};
    VkPhysicalDeviceProperties2 info{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2, &driver};
    properties(gpu, &info);
    if (driver.driverID != VK_DRIVER_ID_MESA_TURNIP) fail("the selected Vulkan driver is not Mesa Turnip");
    std::fprintf(stderr, "iDroid Turnip active: %s (%s)\n", info.properties.deviceName, driver.driverInfo);
    return true;
}
} // namespace

extern "C" VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetInstanceProcAddr(VkInstance instance, const char* name) {
    static const auto get = openTurnip();
    if (instance) {
        static const bool identified = identify(get, instance);
        (void)identified;
    }
    if (!std::strcmp(name, "vkGetInstanceProcAddr")) return reinterpret_cast<PFN_vkVoidFunction>(&vkGetInstanceProcAddr);
    return get(instance, name);
}
