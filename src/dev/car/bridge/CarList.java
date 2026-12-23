package dev.car.bridge;

import java.util.*;
import java.util.regex.*;

/**
 * The CAN box car list in Car Info's CarType format: company (CAN box maker) › brand › model › car.
 * This is a catalog of configuration names, not a list of verified signals.
 * The list is read from the Car Info app installed on the head unit
 * (see CarListSource); it is never shipped inside CarBridge. Pure Java so it can be tested.
 */
final class CarList {
    static final class Node {
        final String kind,name,id,parent;final int value;
        final List<Node> children=new ArrayList<>();
        Node(String kind,String name,String id,String parent,int value){
            this.kind=kind;this.name=name;this.id=id;this.parent=parent;this.value=value;
        }
        boolean isCar(){return "car".equals(kind);}
    }
    final List<Node> companies=new ArrayList<>();
    final Map<String,Node> byId=new HashMap<>();
    private final Map<Integer,Integer> counts=new HashMap<>();
    int cars;

    private static final Pattern TAG=Pattern.compile("<(company|brand|brandType|car)\\b([^>]*)>");
    private static final Pattern ATTR=Pattern.compile("(\\w+)\\s*=\\s*\"([^\"]*)\"");

    static CarList parse(String xml){
        CarList l=new CarList();
        if(xml==null)return l;
        String text=xml.replaceAll("(?s)<!--.*?-->","");
        List<Node> order=new ArrayList<>();
        Matcher m=TAG.matcher(text);
        while(m.find()){
            Map<String,String> a=new HashMap<>();
            Matcher am=ATTR.matcher(m.group(2));
            while(am.find())a.put(am.group(1),unescape(am.group(2)));
            String id=a.get("id"),name=a.get("name");
            if(id==null||name==null)continue;
            int value;
            try{value=Integer.parseInt(a.getOrDefault("value","-1").trim());}catch(NumberFormatException e){value=-1;}
            Node n=new Node(m.group(1),name.trim(),id,a.getOrDefault("pid","-1"),value);
            if(l.byId.containsKey(id))continue;
            l.byId.put(id,n);order.add(n);
        }
        for(Node n:order){
            if("company".equals(n.kind)){l.companies.add(n);continue;}
            Node p=l.byId.get(n.parent);
            if(p!=null)p.children.add(n);
            if(n.isCar()){l.cars++;l.counts.merge(n.value,1,Integer::sum);}
        }
        return l;
    }
    private static String unescape(String s){
        return s.replace("&amp;","&").replace("&lt;","<").replace("&gt;",">").replace("&quot;","\"").replace("&apos;","'");
    }
    boolean isEmpty(){return cars==0;}
    List<Node> matching(String text){
        String[] words=text.toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<Node> matches=new ArrayList<>();
        for(Node n:byId.values()){
            if(!n.isCar())continue;
            String path=path(n).toLowerCase(Locale.ROOT)+(n.value>=0?" "+n.value:"");
            boolean found=true;
            for(String token:words)if(!path.contains(token)){found=false;break;}
            if(found)matches.add(n);
        }
        matches.sort(Comparator.comparing(this::path,String.CASE_INSENSITIVE_ORDER));
        return matches;
    }
    /** True when no other car in the whole list uses this number, so the number alone names the entry. */
    boolean unique(int value){return counts.getOrDefault(value,0)==1;}
    Node company(Node n){
        Node at=n;
        for(int guard=0;at!=null&&!"company".equals(at.kind)&&guard<8;guard++)at=byId.get(at.parent);
        return at;
    }
    Node ancestor(Node n,String kind){
        Node at=n;
        for(int guard=0;at!=null&&!kind.equals(at.kind)&&guard<8;guard++)at=byId.get(at.parent);
        return at;
    }
    List<Node> carsWithValue(int value){
        List<Node> out=new ArrayList<>();
        for(Node n:byId.values())if(n.isCar()&&n.value==value)out.add(n);
        return out;
    }
    /** Cars whose own name or model name matches, in list order, for shortcuts such as every Camry entry. */
    List<Node> search(String regex){
        Pattern p=Pattern.compile(regex,Pattern.CASE_INSENSITIVE);
        List<Node> out=new ArrayList<>();
        for(Node c:companies)collect(c,p,out);
        return out;
    }
    private void collect(Node n,Pattern p,List<Node> out){
        for(Node k:n.children){
            if(k.isCar()){
                Node model=ancestor(k,"brandType");
                if(p.matcher(k.name).find()||(model!=null&&p.matcher(model.name).find()))out.add(k);
            }else collect(k,p,out);
        }
    }
    /** "Hiworld › Toyota/Lexus › Camry › 2012-Present Camry (North America)" */
    String path(Node car){
        Deque<String> parts=new ArrayDeque<>();
        Node at=car;
        for(int guard=0;at!=null&&guard<8;guard++){parts.addFirst(at.name);at=byId.get(at.parent);}
        return String.join(" › ",parts);
    }
    /** A vehicle profile from a car entry. The make comes from the names (Lexus inside Toyota/Lexus, for example),
     * the model from the model group, the year only when the name gives one year rather than a range. */
    Car.Profile profile(Node car,String origin){
        Node model=ancestor(car,"brandType"),brand=ancestor(car,"brand");
        String brandName=brand==null?"":brand.name;
        Car.Profile byName=Car.recognize(car.name+" "+(model==null?"":model.name));
        String make=byName.make;
        if(make.isEmpty()||(!brandName.isEmpty()&&!brandName.toLowerCase(Locale.ROOT).contains(make.toLowerCase(Locale.ROOT))&&
            !car.name.toLowerCase(Locale.ROOT).contains(make.toLowerCase(Locale.ROOT)))){
            Car.Profile byBrand=Car.recognize(brandName);
            make=byBrand.known()?byBrand.make:brandName.split("/")[0].trim();
        }
        String modelName=model!=null?model.name:byName.model;
        // "CAMRY" or "camry" becomes the usual "Camry" when the name is a known model.
        if(!byName.model.isEmpty()&&byName.model.equalsIgnoreCase(modelName))modelName=byName.model;
        return new Car.Profile(make,modelName,Car.yearOf(car.name),Car.powertrainOf(car.name),origin);
    }
}
