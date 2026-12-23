package dev.car.bridge;

import java.util.*;

final class JanFrames {
    // The first eight and last two transactions are direct arguments.
    // 9..12 contain a presence flag, then a fixed-layout Android Parcelable.
    // ~ marks float, $ marks String, ? marks boolean, everything else is int.
    static final String[] GROUP = {"","reverse","lights","radar.rear","radar.front","steering","door","power","climate","base","air","trip","light","radar.left","radar.right"};
    static final String[] FORMAT = {
        "", "state", "turn_state", "left left_mid right_mid right max",
        "left left_mid right_mid right max", "angle",
        "?front_left ?front_right ?rear_left ?rear_right ?hood ?trunk","?acc",
        "$left_temp $right_temp ac $fan $outside_temp",
        "car_keepup_on auto_brake_on acc_state gear_position safebelt_warn_left safebelt_warn_right front_box rear_box rear_right_door rear_left_door front_right_door front_left_door safebelt_warn_rear_right safebelt_warn_rear_middle safebelt_warn_rear_left current_driver_position glove_box_status",
        "temp_unit air_on ac_on cycle_on auto_on auto_small_on dual_on max_front_on rear_on blow_window_on blow_head_on blow_foot_on wind_level wind_level_max ~temp_left ~temp_right ~temp_step aqs_cycle_on ac_max_on left_seat_warm right_seat_warm seat_warm_max left_seat_cool right_seat_cool seat_cool_max left_seat_autowarm_on right_seat_autowarm_on left_seat_autocool_on right_seat_autocool_on rear_fan_on rear_seat_left_warm_on rear_seat_middle_warm_on rear_seat_right_warm_on steer_wheel_warm_on front_window_warm_on air_clean_on air_style ion_on_off right_blow_window_on right_blow_head_on right_blow_foot_on right_window_level right_window_level_max rear_temp_level rear_temp_level_max right_auto_on left_auto_on driver_seat_massage passenger_seat_massage",
        "~instant_speed ~outside_temp limit_speed remain_power ~cruising_range ~mileage_driven ~driving_instantaneous_speed",
        "backlight width_lamp low_beam high_beam left_turn_led right_turn_led double_flash_led front_defrost_led rear_defrost_led esp_led charge_state ambient_led auto_high_beam",
        "rear rear_mid front_mid front max", "front front_mid rear_mid rear max"
    };
    interface Input {
        int integer();
        float decimal();
        String string();
        int bytesLeft();
    }
    static Map<String,Object> decode(int code, Input input) {
        if(code<1 || code>=FORMAT.length) throw new IllegalArgumentException();
        Map<String,Object> result=new LinkedHashMap<>();
        String[] fields=FORMAT[code].split(" ");
        if(code>=9 && code<=12 && input.integer()==0) return result;
        if(code!=8 && input.bytesLeft()!=fields.length*4) throw new IllegalArgumentException();
        for(String f:fields) {
            Object value;
            switch(f.charAt(0)) {
                case '~': float x=input.decimal(); value=Float.isFinite(x)?Float.valueOf(x):null; break;
                case '$': String str=input.string(); value=str!=null && str.length()<=80?str:null; break;
                case '?': value=input.integer()==0?0:1; break;
                default: value=input.integer();
            }
            result.put(GROUP[code]+"."+f.replaceFirst("^[~$?]",""),value);
        }
        if(input.bytesLeft()!=0) throw new IllegalArgumentException();
        return result;
    }
}
