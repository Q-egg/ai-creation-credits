package com.aicreationcredits.utils;

import com.aicreationcredits.dto.UserDTO;

public class UserHolder {
    private static final ThreadLocal<UserDTO> tl = new ThreadLocal<>();

    private static final ThreadLocal<Boolean> console = new ThreadLocal<>();

    public static void markConsoleSession() {
        console.set(true);
    }

    public static boolean isConsoleSession() {
        return Boolean.TRUE.equals(console.get());
    }

    public static void saveUser(UserDTO user){
        tl.set(user);
    }

    public static long viewerId() {
        UserDTO user = getUser();
        return user == null ? 0L : user.getId();
    }

    public static UserDTO getUser(){
        return tl.get();
    }

    public static void removeUser(){
        tl.remove();
        console.remove();
    }
}
